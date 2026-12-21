package net.p3pp3rf1y.devclientautomation.regression.actions;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import net.minecraft.SharedConstants;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.Holder;
import net.minecraft.core.component.DataComponentMap;
import net.minecraft.server.Bootstrap;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.p3pp3rf1y.sophisticatedcore.api.IStorageWrapper;
import net.p3pp3rf1y.sophisticatedcore.client.gui.SettingsScreen;
import net.p3pp3rf1y.sophisticatedcore.common.gui.SettingsContainerMenu;
import net.p3pp3rf1y.sophisticatedcore.settings.SettingsHandler;
import net.p3pp3rf1y.sophisticatedcore.settings.itemdisplay.ItemDisplaySettingsCategory;
import net.p3pp3rf1y.sophisticatedcore.settings.memory.MemorySettingsCategory;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Function;
import java.util.stream.Stream;

import static net.p3pp3rf1y.devclientautomation.regression.actions.RegressionActionProgress.FAILED;
import static net.p3pp3rf1y.devclientautomation.regression.actions.RegressionActionProgress.PASSED;
import static net.p3pp3rf1y.devclientautomation.regression.actions.RegressionActionProgress.WAITING;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class SettingsActionObservationTest {
	private static final Gson GSON = new Gson();

	@BeforeAll
	static void bootstrap() {
		SharedConstants.tryDetectVersion();
		Bootstrap.bootStrap();
	}

	@Test
	void tickDoesNotSubmitAnotherReadWhileTheServerReadIsPending() {
		SelectionFixture fixture = new SelectionFixture();

		assertEquals(WAITING, fixture.tick(11));
		assertEquals(WAITING, fixture.tick(12));

		assertEquals(1, fixture.submissions);
		assertTrue(fixture.action.expectedActual().isEmpty());
	}

	@Test
	void tickKeepsDetachedFirstAndLatestObservationsInBoundedHistory() {
		SelectionFixture fixture = new SelectionFixture();

		fixture.tick(11);
		fixture.complete();
		fixture.serverSlots.clear();
		fixture.tick(13);
		JsonObject first = actual(fixture.action).getAsJsonObject("first");
		fixture.tick(14);
		fixture.complete();
		fixture.tick(16);
		fixture.tick(17);
		fixture.complete();
		fixture.tick(18);
		JsonObject samples = actual(fixture.action);

		assertEquals(11, first.get("submissionTick").getAsInt());
		assertEquals(13, first.get("consumptionTick").getAsInt());
		assertTrue(first.getAsJsonObject("server").getAsJsonObject("settings").get("displaySelected").getAsBoolean());
		assertEquals("minecraft:diamond", first.getAsJsonObject("server").getAsJsonObject("settings").get("memoryItem").getAsString());
		assertEquals(3, samples.get("completedCount").getAsInt());
		assertEquals(4, samples.size());
		assertEquals(first, samples.getAsJsonObject("first"));
		assertEquals(3, samples.getAsJsonObject("latest").get("submissionOrdinal").getAsInt());
		assertEquals(3, samples.getAsJsonObject("latest").get("consumptionOrdinal").getAsInt());
		assertEquals("unavailable", samples.getAsJsonObject("latest").getAsJsonObject("client").getAsJsonObject("side").get("settings").getAsString());
	}

	@Test
	void tickPreservesThePreviousObservationWhenTheClientMenuDisappears() {
		SelectionFixture fixture = new SelectionFixture();
		fixture.tick(11);
		fixture.complete();
		fixture.tick(12);
		Map<String, Object> before = fixture.action.expectedActual();
		fixture.tick(13);
		fixture.complete();
		fixture.client.containerMenu = null;

		RegressionActionProgress result = fixture.tick(14);

		assertEquals(FAILED, result);
		assertEquals(RegressionActionFailure.Kind.INFRASTRUCTURE, fixture.action.failureKind());
		assertEquals("Settings or storage menu is not open on client", fixture.action.failure());
		assertSame(before, fixture.action.expectedActual());
	}

	@Test
	void originalDeadlineRunsBeforeConsumingAndDoesNotCancelTheRead() {
		SelectionFixture fixture = new SelectionFixture();
		for (int tick = 0; tick <= 100; tick++) {
			assertEquals(WAITING, fixture.tick(tick));
		}
		fixture.complete();
		assertEquals(FAILED, fixture.tick(101));
		assertEquals(RegressionActionFailure.Kind.ASSERTION, fixture.action.failureKind());
		assertEquals("Memory/display settings did not persist on server and client", fixture.action.failure());
		assertTrue(fixture.action.expectedActual().isEmpty());
		assertEquals(1, fixture.submissions);
		assertFalse(fixture.pending.isCancelled());
	}

	@Test
	void exceptionalReadKeepsAwaitClassificationAndDoesNotReplaceThePreviousPair() {
		SelectionFixture fixture = new SelectionFixture();
		assertEquals(WAITING, fixture.tick(1));
		fixture.complete();
		assertEquals(WAITING, fixture.tick(2));
		Map<String, Object> before = fixture.action.expectedActual();
		assertEquals(WAITING, fixture.tick(3));
		RegressionActionFailure failure = RegressionActionFailure.infrastructure("server read failed");
		fixture.pending.completeExceptionally(failure);
		assertEquals(FAILED, fixture.tick(4));
		assertEquals(RegressionActionFailure.Kind.INFRASTRUCTURE, fixture.action.failureKind());
		assertSame(failure, fixture.action.failureException().getCause());
		assertSame(before, fixture.action.expectedActual());
	}

	@ParameterizedTest
	@MethodSource("distinctDispatchReturns")
	void tickPublishesDispatchObservations(DispatchReturns returns) {
		ClickFixture fixture = new ClickFixture();
		Screen replacement = mock(Screen.class);
		AtomicReference<JsonObject> beforePress = new AtomicReference<>();
		when(fixture.screen.mouseClicked(any(), eq(false))).thenAnswer(call -> {
			beforePress.set(actual(fixture.action).deepCopy());
			fixture.active.set(replacement);
			return returns.pressHandled();
		});
		when(fixture.screen.mouseReleased(any())).thenReturn(returns.releaseHandled());

		RegressionActionProgress progress = fixture.action.tick();

		assertEquals(WAITING, progress);
		assertEquals(8, beforePress.get().getAsJsonObject("pre").get("x").getAsInt());
		assertEquals("unavailable", beforePress.get().get("post").getAsString());
		JsonObject result = actual(fixture.action);
		assertEquals(returns.pressHandled(), result.get("pressHandled").getAsBoolean());
		assertEquals(returns.releaseHandled(), result.get("releaseHandled").getAsBoolean());
		assertTrue(result.getAsJsonObject("post").get("screenChanged").getAsBoolean());
		assertEquals(replacement.getClass().getName(), result.getAsJsonObject("post").getAsJsonObject("screen").get("type").getAsString());
		fixture.verifyDispatch(true);
		assertEquals(3, fixture.screenReads.get());
	}

	@ParameterizedTest
	@MethodSource("dispatchVerdictCases")
	void tickKeepsTheConfiguredDelayIndependentOfDispatchReturns(DispatchVerdictCase params) {
		ClickFixture fixture = new ClickFixture();
		when(fixture.screen.mouseClicked(any(), eq(false))).thenReturn(params.returns().pressHandled());
		when(fixture.screen.mouseReleased(any())).thenReturn(params.returns().releaseHandled());
		for (int tick = 0; tick < params.boundary().priorTicks; tick++) {
			fixture.action.tick();
		}

		RegressionActionProgress progress = fixture.action.tick();

		assertEquals(params.boundary().expected, progress);
		fixture.verifyDispatch(true);
	}

	@ParameterizedTest
	@EnumSource(DispatchStage.class)
	void tickPreservesTheOriginalDispatchFailureWithoutReadingThePostScreen(DispatchStage stage) {
		ClickFixture fixture = new ClickFixture();
		RuntimeException original = new IllegalStateException("original dispatch");
		if (stage == DispatchStage.RELEASE) {
			when(fixture.screen.mouseClicked(any(), eq(false))).thenReturn(false);
			when(fixture.screen.mouseReleased(any())).thenThrow(original);
		} else {
			when(fixture.screen.mouseClicked(any(), eq(false))).thenThrow(original);
		}
		IllegalStateException failure = assertThrows(IllegalStateException.class, fixture.action::tick);

		assertSame(original, failure);
		JsonObject result = actual(fixture.action);
		assertEquals(stage.pressResult, result.get("pressHandled"));
		assertEquals("unavailable", result.get("releaseHandled").getAsString());
		assertEquals("unavailable", result.get("post").getAsString());
		assertEquals(2, fixture.screenReads.get());
		fixture.verifyDispatch(stage == DispatchStage.RELEASE);
	}

	private static Stream<DispatchReturns> distinctDispatchReturns() {
		return Stream.of(new DispatchReturns(false, true), new DispatchReturns(true, false));
	}

	private record DispatchReturns(boolean pressHandled, boolean releaseHandled) {
	}

	private static Stream<DispatchVerdictCase> dispatchVerdictCases() {
		return distinctDispatchReturns().flatMap(returns -> Stream.of(DelayBoundary.values()).map(boundary -> new DispatchVerdictCase(returns, boundary)));
	}

	private record DispatchVerdictCase(DispatchReturns returns, DelayBoundary boundary) {
		@Override
		public String toString() {
			return returns + " / " + boundary;
		}
	}

	private enum DelayBoundary {
		DISPATCH(0, WAITING), FIRST_WAIT(1, WAITING), SECOND_WAIT(2, WAITING), COMPLETION(3, PASSED);

		private final int priorTicks;
		private final RegressionActionProgress expected;

		DelayBoundary(int priorTicks, RegressionActionProgress expected) {
			this.priorTicks = priorTicks;
			this.expected = expected;
		}
	}

	private enum DispatchStage {
		PRESS(new JsonPrimitive("unavailable")), RELEASE(new JsonPrimitive(false));

		private final JsonPrimitive pressResult;

		DispatchStage(JsonPrimitive pressResult) {
			this.pressResult = pressResult;
		}
	}

	private static JsonObject actual(RegressionActionExecution action) {
		return GSON.toJsonTree(action.expectedActual().get("actual")).getAsJsonObject();
	}

	private static final class SelectionFixture {
		private final RegressionExecutionContext context = mock(RegressionExecutionContext.class);
		private final LocalPlayer client = mock(LocalPlayer.class);
		private final ServerPlayer server = mock(ServerPlayer.class);
		private final List<Integer> serverSlots = new ArrayList<>(List.of(0));
		private final RegressionActionExecution action;
		private CompletableFuture<Object> pending;
		private Function<ServerPlayer, Object> sampler;
		private int submissions;

		private SelectionFixture() {
			Minecraft minecraft = mock(Minecraft.class);
			minecraft.player = client;
			when(context.minecraft()).thenReturn(minecraft);
			server.containerMenu = menu(serverSlots);
			client.containerMenu = menu(List.of());
			doAnswer(call -> {
				if (pending != null && !pending.isDone()) {
					throw new AssertionError("submitted another server read while one was pending");
				}
				submissions++;
				sampler = call.getArgument(0);
				pending = new CompletableFuture<>();
				return pending;
			}).when(context).onServerResult(any());
			action = new AssertSettingsSelectionAction().start(context, new AssertSettingsSelectionAction.Arguments(0, true), () -> null);
		}

		private static SettingsContainerMenu<?> menu(List<Integer> slots) {
			SettingsContainerMenu<?> menu = mock(SettingsContainerMenu.class);
			IStorageWrapper wrapper = mock(IStorageWrapper.class);
			SettingsHandler settings = mock(SettingsHandler.class);
			MemorySettingsCategory memory = mock(MemorySettingsCategory.class);
			ItemDisplaySettingsCategory display = mock(ItemDisplaySettingsCategory.class);
			doReturn(wrapper).when(menu).getStorageWrapper();
			when(wrapper.getSettingsHandler()).thenReturn(settings);
			when(settings.getTypeCategory(MemorySettingsCategory.class)).thenReturn(memory);
			when(settings.getTypeCategory(ItemDisplaySettingsCategory.class)).thenReturn(display);
			when(memory.getSlotFilterStack(0, false)).thenReturn(Optional.of(new ItemStack(Holder.direct(Items.DIAMOND, DataComponentMap.EMPTY))));
			when(display.getSlots()).thenReturn(slots);
			when(display.getSlotColor(0)).thenReturn(Optional.of(0x123456));
			return menu;
		}

		private void complete() {
			pending.complete(sampler.apply(server));
		}

		private RegressionActionProgress tick(int tick) {
			when(context.coordinatorTicks()).thenReturn(tick);
			return action.tick();
		}
	}

	private static final class ClickFixture {
		private final SettingsScreen screen = mock(SettingsScreen.class);
		private final AtomicReference<Screen> active = new AtomicReference<>(screen);
		private final AtomicInteger screenReads = new AtomicInteger();
		private final RegressionActionExecution action;

		private ClickFixture() {
			SettingsContainerMenu<?> menu = mock(SettingsContainerMenu.class);
			Slot slot = mock(Slot.class);
			doReturn(menu).when(screen).getMenu();
			when(menu.getStorageInventorySlots()).thenReturn(List.of(slot));
			action = new ClickSettingsControlAction().start(mock(RegressionExecutionContext.class),
					new ClickSettingsControlAction.Arguments(ClickSettingsControlAction.Operation.SLOT, 0), () -> {
						screenReads.incrementAndGet();
						return active.get();
					});
		}

		private void verifyDispatch(boolean released) {
			InOrder order = inOrder(screen);
			ArgumentCaptor<MouseButtonEvent> event = ArgumentCaptor.forClass(MouseButtonEvent.class);
			order.verify(screen).mouseMoved(8, 8);
			order.verify(screen).mouseClicked(event.capture(), eq(false));
			if (released) {
				order.verify(screen).mouseReleased(event.getValue());
			}
			verify(screen, times(1)).mouseMoved(8, 8);
			verify(screen, times(1)).mouseClicked(any(), eq(false));
			verify(screen, times(released ? 1 : 0)).mouseReleased(any());
		}
	}
}
