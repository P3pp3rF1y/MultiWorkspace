package net.p3pp3rf1y.devclientautomation.regression.actions;

import net.minecraft.SharedConstants;
import net.minecraft.core.Holder;
import net.minecraft.core.component.DataComponentMap;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ReliquaryCuriosActionTest {
	@BeforeAll
	static void bootstrap() {
		SharedConstants.tryDetectVersion();
		Bootstrap.bootStrap();
	}

	@ParameterizedTest
	@MethodSource("activationCases")
	void activatedRequiresTheOwnedClientCloakRegardlessOfClientLight(ActivationCase scenario) {
		AssertReliquaryCuriosAction.Sample server = activeHand(0, "owned fixture");
		AssertReliquaryCuriosAction.Sample client = activeHand(scenario.light, scenario.cloak.name);

		boolean activated = AssertReliquaryCuriosAction.activated("owned fixture", server, client);

		assertEquals(scenario.cloak == ClientCloak.OWNED, activated);
	}

	@ParameterizedTest
	@ValueSource(ints = {0, 1})
	void serverDarkRequiresZeroServerLight(int light) {
		AssertReliquaryCuriosAction.Sample server = readyHand(light, "owned fixture");

		boolean dark = AssertReliquaryCuriosAction.serverDark(server);

		assertEquals(light == 0, dark);
	}

	@ParameterizedTest
	@EnumSource(ClientCloak.class)
	void readyRequiresTheOwnedClientCloakButNotClientDarkness(ClientCloak cloak) {
		AssertReliquaryCuriosAction.Sample server = readyHand(0, "owned fixture");
		AssertReliquaryCuriosAction.Sample client = readyHand(15, cloak.name);

		boolean ready = AssertReliquaryCuriosAction.ready("owned fixture", server, client);

		assertEquals(cloak == ClientCloak.OWNED, ready);
	}

	@ParameterizedTest
	@EnumSource(WornState.class)
	void wornRequiresTheFixtureAndEffectRegardlessOfClientLight(WornState state) {
		ItemStack fixture = namedFixture();
		AssertReliquaryCuriosAction.Sample server = new AssertReliquaryCuriosAction.Sample(0, false, false, "", false, fixture, true);
		AssertReliquaryCuriosAction.Sample client = state.sample(fixture);

		boolean worn = AssertReliquaryCuriosAction.worn(fixture, server, client);

		assertEquals(state == WornState.WORN, worn);
	}

	@ParameterizedTest
	@EnumSource(ClearState.class)
	void clearRequiresAnEmptySlotAndNoEffectRegardlessOfClientLight(ClearState state) {
		ItemStack fixture = namedFixture();
		AssertReliquaryCuriosAction.Sample server = new AssertReliquaryCuriosAction.Sample(0, false, false, "", false, ItemStack.EMPTY, false);
		AssertReliquaryCuriosAction.Sample client = state.sample(fixture);

		boolean clear = AssertReliquaryCuriosAction.clear(server, client);

		assertEquals(state == ClearState.CLEARED, clear);
	}

	@Test
	void interruptedCleanupClearsOnlyAnExactOwnedStackAndIsIdempotent() {
		ItemStack fixture = namedFixture();
		List<ItemStack> writes = new ArrayList<>();
		AssertReliquaryCuriosAction.clearFixture(fixture.copy(), fixture, writes::add);
		AssertReliquaryCuriosAction.clearFixture(ItemStack.EMPTY, fixture, writes::add);
		assertEquals(List.of(ItemStack.EMPTY), writes);
	}

	@ParameterizedTest
	@EnumSource(Replacement.class)
	void clearFixtureDoesNotRemoveAReplacement(Replacement replacement) {
		ItemStack fixture = namedFixture();
		ItemStack changed = fixture.copy();
		switch (replacement) {
			case OWNER -> changed.set(DataComponents.CUSTOM_NAME, Component.literal("replacement"));
			case COUNT -> changed.setCount(2);
		}
		List<ItemStack> writes = new ArrayList<>();

		assertThrows(RegressionActionFailure.class, () -> AssertReliquaryCuriosAction.clearFixture(changed, fixture, writes::add));

		assertTrue(writes.isEmpty());
	}

	private static ItemStack namedFixture() {
		ItemStack stack = new ItemStack(Holder.direct(Items.STICK, DataComponentMap.EMPTY));
		stack.set(DataComponents.CUSTOM_NAME, Component.literal("owned fixture"));
		return stack;
	}

	private static AssertReliquaryCuriosAction.Sample activeHand(int light, String name) {
		return new AssertReliquaryCuriosAction.Sample(light, true, true, name, true, ItemStack.EMPTY, true);
	}

	private static AssertReliquaryCuriosAction.Sample readyHand(int light, String name) {
		return new AssertReliquaryCuriosAction.Sample(light, false, false, name, true, ItemStack.EMPTY, false);
	}

	private static Stream<ActivationCase> activationCases() {
		return Stream.of(0, 15).flatMap(light -> Stream.of(ClientCloak.values()).map(cloak -> new ActivationCase(light, cloak)));
	}

	private record ActivationCase(int light, ClientCloak cloak) {
	}

	private enum ClientCloak {
		OWNED("owned fixture"), REPLACEMENT("different cloak");

		private final String name;

		ClientCloak(String name) {
			this.name = name;
		}
	}

	private enum WornState {
		WORN, MISSING_SLOT, MISSING_EFFECT, ORDINARY_COPY;

		private AssertReliquaryCuriosAction.Sample sample(ItemStack fixture) {
			return new AssertReliquaryCuriosAction.Sample(15, false, false, "", this == ORDINARY_COPY, this == MISSING_SLOT ? ItemStack.EMPTY : fixture.copy(),
					this != MISSING_EFFECT);
		}
	}

	private enum ClearState {
		CLEARED, OCCUPIED, LINGERING_EFFECT;

		private AssertReliquaryCuriosAction.Sample sample(ItemStack fixture) {
			return new AssertReliquaryCuriosAction.Sample(15, false, false, "", false, this == OCCUPIED ? fixture.copy() : ItemStack.EMPTY,
					this == LINGERING_EFFECT);
		}
	}

	private enum Replacement {
		OWNER, COUNT
	}
}
