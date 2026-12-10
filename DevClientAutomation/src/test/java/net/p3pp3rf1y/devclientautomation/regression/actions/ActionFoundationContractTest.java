package net.p3pp3rf1y.devclientautomation.regression.actions;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.p3pp3rf1y.devclientautomation.regression.RegressionActionRegistry;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.Set;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class ActionFoundationContractTest {
	@ParameterizedTest
	@MethodSource("placementArguments")
	void bindPlaceHeldBlockReadsOffsetSneakingAndServerConfirmation(PlacementParams params) {
		PlaceHeldBlockAction action = new PlaceHeldBlockAction();

		BoundRegressionAction<?> bound = RegressionActionTestSupport.bind(action, params.json());
		PlaceHeldBlockAction.Arguments arguments = RegressionActionTestSupport.arguments(bound, PlaceHeldBlockAction.Arguments.class);

		assertEquals(params.expected(), arguments);
	}

	private static Stream<PlacementParams> placementArguments() {
		return Stream.of(new PlacementParams("{}", new PlaceHeldBlockAction.Arguments(0, 0, 0, false, false)),
				new PlacementParams("{\"offset\":[0,0,-1]}", new PlaceHeldBlockAction.Arguments(0, 0, -1, false, false)),
				new PlacementParams("{\"offset\":[0,1,0],\"sneaking\":true}", new PlaceHeldBlockAction.Arguments(0, 1, 0, true, false)),
				new PlacementParams("{\"offset\":[0,1,0],\"sneaking\":true,\"awaitServer\":true}", new PlaceHeldBlockAction.Arguments(0, 1, 0, true, true)),
				new PlacementParams("{\"offset\":[0,0,-1],\"awaitServer\":true}", new PlaceHeldBlockAction.Arguments(0, 0, -1, false, true)),
				new PlacementParams("{\"sneaking\":true}", new PlaceHeldBlockAction.Arguments(0, 0, 0, true, false)));
	}

	private record PlacementParams(String json, PlaceHeldBlockAction.Arguments expected) {
	}

	@ParameterizedTest
	@ValueSource(strings = {"{\"sneaking\":\"true\"}", "{\"awaitServer\":\"true\"}", "{\"offset\":[0,0]}", "{\"offset\":[0,0,0.5]}",
			"{\"offset\":[0,0,\"-1\"]}", "{\"sneaking\":1}", "{\"offset\":[0,true,-1]}", "{\"unexpected\":true}"})
	void bindPlaceHeldBlockRejectsMalformedArguments(String json) {
		PlaceHeldBlockAction action = new PlaceHeldBlockAction();

		assertThrows(IllegalArgumentException.class, () -> RegressionActionTestSupport.bind(action, json));
	}

	@Test
	void metadataDeclaresPlacementRevisionAndDependencies() {
		PlaceHeldBlockAction action = new PlaceHeldBlockAction();

		RegressionActionMetadata metadata = action.metadata();

		assertEquals(new RegressionActionMetadata("player.placeHeldBlock", "2", Set.of("minecraft:client")), metadata);
	}

	@Test
	void bindReloadTankRejectsServerConfirmation() {
		ReloadTankAction action = new ReloadTankAction();

		assertThrows(IllegalArgumentException.class, () -> RegressionActionTestSupport.bind(action, "{\"awaitServer\":true}"));
	}

	@Test
	void bindRegisteredReloadTankRejectsServerConfirmation() {
		RegressionAction action = new RegressionActionRegistry().require("fixture.tank.reload");
		JsonObject arguments = JsonParser.parseString("{\"awaitServer\":true}").getAsJsonObject();

		assertThrows(IllegalArgumentException.class, () -> action.bind(arguments, "tank reload"));
	}

	@Test
	void bindAssertDoubleChestAcceptsDefaultArguments() {
		AssertDoubleChestAction action = new AssertDoubleChestAction();

		assertDoesNotThrow(() -> RegressionActionTestSupport.bind(action, "{}"));
	}

	@Test
	void bindAssertDoubleChestRejectsForceJoin() {
		AssertDoubleChestAction action = new AssertDoubleChestAction();

		assertThrows(IllegalArgumentException.class, () -> RegressionActionTestSupport.bind(action, "{\"forceJoin\":true}"));
	}

	@Test
	void bindUseHeldItemAcceptsOnlyEmptyArguments() {
		assertNoArguments(new UseHeldItemAction(), "player.useHeldItem");
	}

	@Test
	void bindCloseMenuAcceptsOnlyEmptyArguments() {
		assertNoArguments(new CloseMenuAction(), "menu.close");
	}

	@Test
	void storageBlockLinkBindsOptionalSavedLinkerName() {
		LinkTargetStorageBlockAction action = new LinkTargetStorageBlockAction();
		assertEquals("",
				RegressionActionTestSupport.arguments(RegressionActionTestSupport.bind(action, "{}"), LinkTargetStorageBlockAction.Arguments.class).saveAs());
		assertEquals("linker", RegressionActionTestSupport
				.arguments(RegressionActionTestSupport.bind(action, "{\"saveAs\": \"linker\"}"), LinkTargetStorageBlockAction.Arguments.class).saveAs());
		assertThrows(IllegalArgumentException.class, () -> RegressionActionTestSupport.bind(action, "{\"saveAs\": 1}"));
	}
	@Test
	void mainHandItemBindsDefaultCountAndRejectsWrongTypes() {
		CreateMainHandItemAction action = new CreateMainHandItemAction();
		CreateMainHandItemAction.Arguments arguments = RegressionActionTestSupport
				.arguments(RegressionActionTestSupport.bind(action, "{\"item\": \"sophisticatedstorage:barrel\"}"), CreateMainHandItemAction.Arguments.class);
		assertEquals("sophisticatedstorage:barrel", arguments.item());
		assertEquals(1, arguments.count());
		RegressionActionTestSupport.assertMetadata(action, "player.createMainHandItem", Set.of("minecraft:client"));
		assertThrows(IllegalArgumentException.class, () -> RegressionActionTestSupport.bind(action, "{\"item\": false}"));
		assertThrows(IllegalArgumentException.class, () -> RegressionActionTestSupport.bind(action, "{\"item\": \"minecraft:stone\", \"count\": 0}"));
		assertThrows(IllegalArgumentException.class, () -> RegressionActionTestSupport.bind(action, "{\"item\": \"minecraft:stone\", \"count\": 1.5}"));
	}

	@Test
	void storageBlockWaitBindsTimeoutAndRejectsUnknownArguments() {
		AwaitStorageBlockAction action = new AwaitStorageBlockAction();
		assertEquals(100,
				RegressionActionTestSupport.arguments(RegressionActionTestSupport.bind(action, "{}"), AwaitStorageBlockAction.Arguments.class).timeoutTicks());
		assertEquals(20, RegressionActionTestSupport
				.arguments(RegressionActionTestSupport.bind(action, "{\"timeoutTicks\": 20}"), AwaitStorageBlockAction.Arguments.class).timeoutTicks());
		assertThrows(IllegalArgumentException.class, () -> RegressionActionTestSupport.bind(action, "{\"timeoutTicks\": true}"));
	}

	@Test
	void storageSlotBindsDefaultAndRejectsInvalidValues() {
		SetStorageBlockSlotAction action = new SetStorageBlockSlotAction();
		SetStorageBlockSlotAction.Arguments arguments = RegressionActionTestSupport.arguments(
				RegressionActionTestSupport.bind(action, "{\"item\": \"minecraft:diamond\", \"count\": 7}"), SetStorageBlockSlotAction.Arguments.class);
		assertEquals(0, arguments.slot());
		assertEquals("minecraft:diamond", arguments.item());
		assertThrows(IllegalArgumentException.class,
				() -> RegressionActionTestSupport.bind(action, "{\"slot\": -1, \"item\": \"minecraft:diamond\", \"count\": 1}"));
		assertThrows(IllegalArgumentException.class,
				() -> RegressionActionTestSupport.bind(action, "{\"slot\": 0.5, \"item\": \"minecraft:diamond\", \"count\": 1}"));
		assertThrows(IllegalArgumentException.class, () -> RegressionActionTestSupport.bind(action, "{\"item\": \"minecraft:diamond\", \"count\": \"one\"}"));
		assertThrows(IllegalArgumentException.class, () -> RegressionActionTestSupport.bind(action, "{\"item\": \"minecraft:diamond\", \"count\": 1.5}"));
	}

	@Test
	void bindBindsSettingsGhostSlotAndRejectsInvalidValues() {
		DropSettingsGhostAction action = new DropSettingsGhostAction();
		assertEquals(0, RegressionActionTestSupport.arguments(RegressionActionTestSupport.bind(action, "{}"), DropSettingsGhostAction.Arguments.class).slot());
		assertEquals(3, RegressionActionTestSupport.arguments(RegressionActionTestSupport.bind(action, "{\"slot\":3}"), DropSettingsGhostAction.Arguments.class)
				.slot());

		assertThrows(IllegalArgumentException.class, () -> RegressionActionTestSupport.bind(action, "{\"slot\":-1}"));
		assertThrows(IllegalArgumentException.class, () -> RegressionActionTestSupport.bind(action, "{\"slot\":0.5}"));
		assertThrows(IllegalArgumentException.class, () -> RegressionActionTestSupport.bind(action, "{\"slot\":\"3\"}"));
		assertThrows(IllegalArgumentException.class, () -> RegressionActionTestSupport.bind(action, "{\"slot\":3,\"extra\":true}"));
	}

	@Test
	void playerInventorySlotRequiresValidFixtureValues() {
		SetPlayerInventorySlotAction action = new SetPlayerInventorySlotAction();
		SetPlayerInventorySlotAction.Arguments arguments = RegressionActionTestSupport.arguments(
				RegressionActionTestSupport.bind(action, "{\"slot\": 9, \"item\": \"minecraft:stick\", \"count\": 1}"),
				SetPlayerInventorySlotAction.Arguments.class);
		assertEquals(9, arguments.slot());
		SetPlayerInventorySlotAction.Arguments cleared = RegressionActionTestSupport.arguments(
				RegressionActionTestSupport.bind(action, "{\"slot\": 0, \"item\": \"minecraft:stick\", \"count\": 1, \"clearMatching\": true}"),
				SetPlayerInventorySlotAction.Arguments.class);
		assertEquals(0, cleared.slot());
		assertEquals(true, cleared.clearMatching());
		assertEquals("2", action.metadata().revision());
		assertThrows(IllegalArgumentException.class, () -> RegressionActionTestSupport.bind(action, "{\"item\": \"minecraft:stick\", \"count\": 1}"));
		assertThrows(IllegalArgumentException.class,
				() -> RegressionActionTestSupport.bind(action, "{\"slot\": -1, \"item\": \"minecraft:stick\", \"count\": 1}"));
		assertThrows(IllegalArgumentException.class, () -> RegressionActionTestSupport.bind(action, "{\"slot\": 9, \"item\": 1, \"count\": 1}"));
		assertThrows(IllegalArgumentException.class, () -> RegressionActionTestSupport.bind(action, "{\"slot\": 9, \"item\": \"minecraft:stick\"}"));
		assertThrows(IllegalArgumentException.class,
				() -> RegressionActionTestSupport.bind(action, "{\"slot\": 9, \"item\": \"minecraft:stick\", \"count\": 0}"));
		assertThrows(IllegalArgumentException.class,
				() -> RegressionActionTestSupport.bind(action, "{\"slot\": 9, \"item\": \"minecraft:stick\", \"count\": true}"));
		assertThrows(IllegalArgumentException.class,
				() -> RegressionActionTestSupport.bind(action, "{\"slot\": 9.5, \"item\": \"minecraft:stick\", \"count\": 1}"));
		assertThrows(IllegalArgumentException.class,
				() -> RegressionActionTestSupport.bind(action, "{\"slot\": 9, \"item\": \"minecraft:stick\", \"count\": 1.5}"));
		assertThrows(IllegalArgumentException.class,
				() -> RegressionActionTestSupport.bind(action, "{\"slot\": 9, \"item\": \"minecraft:stick\", \"count\": 1, \"clearMatching\": \"true\"}"));
		assertThrows(IllegalArgumentException.class,
				() -> RegressionActionTestSupport.bind(action, "{\"slot\": 9, \"item\": \"minecraft:stick\", \"count\": 1, \"extra\": true}"));
	}

	@Test
	void menuCloseWaitBindsTimeoutAndRejectsInvalidValues() {
		AwaitMenuClosedAction action = new AwaitMenuClosedAction();
		assertEquals(100,
				RegressionActionTestSupport.arguments(RegressionActionTestSupport.bind(action, "{}"), AwaitMenuClosedAction.Arguments.class).timeoutTicks());
		assertThrows(IllegalArgumentException.class, () -> RegressionActionTestSupport.bind(action, "{\"timeoutTicks\": 0}"));
		assertThrows(IllegalArgumentException.class, () -> RegressionActionTestSupport.bind(action, "{\"timeoutTicks\": \"100\"}"));
		assertThrows(IllegalArgumentException.class, () -> RegressionActionTestSupport.bind(action, "{\"timeoutTicks\": 1.5}"));
		assertThrows(IllegalArgumentException.class, () -> RegressionActionTestSupport.bind(action, "{\"timeoutTicks\": 1, \"extra\": true}"));
	}

	@Test
	void inventoryClickServerConfirmationIsOptInAndBounded() {
		ClickPlayerInventorySlotAction action = new ClickPlayerInventorySlotAction();
		var legacy = RegressionActionTestSupport.arguments(RegressionActionTestSupport.bind(action, "{\"slot\":10}"),
				ClickPlayerInventorySlotAction.Arguments.class);
		var confirmed = RegressionActionTestSupport.arguments(
				RegressionActionTestSupport.bind(action, "{\"area\":\"result\",\"slot\":0,\"awaitServer\":true,\"timeoutTicks\":25}"),
				ClickPlayerInventorySlotAction.Arguments.class);
		assertEquals(false, legacy.awaitServer());
		assertEquals(40, legacy.timeoutTicks());
		assertEquals(true, confirmed.awaitServer());
		assertEquals(25, confirmed.timeoutTicks());
		assertEquals("1", action.metadata().revision());
		assertThrows(IllegalArgumentException.class, () -> RegressionActionTestSupport.bind(action, "{\"awaitServer\":\"true\"}"));
		assertThrows(IllegalArgumentException.class, () -> RegressionActionTestSupport.bind(action, "{\"awaitServer\":true,\"timeoutTicks\":0}"));
	}

	@Test
	void linkedItemCanonicalConfirmationIsOptInAndBounded() {
		AssertLinkedItemContentsAction action = new AssertLinkedItemContentsAction();
		assertEquals("1", action.metadata().revision());
		assertEquals(0,
				RegressionActionTestSupport
						.arguments(RegressionActionTestSupport.bind(action, "{\"slot\":0,\"count\":7}"), AssertLinkedItemContentsAction.Arguments.class)
						.timeoutTicks());
		var bounded = RegressionActionTestSupport.arguments(RegressionActionTestSupport.bind(action, "{\"slot\":0,\"count\":7,\"timeoutTicks\":40}"),
				AssertLinkedItemContentsAction.Arguments.class);
		assertEquals(7, bounded.count());
		assertEquals(40, bounded.timeoutTicks());
		assertThrows(IllegalArgumentException.class, () -> RegressionActionTestSupport.bind(action, "{\"timeoutTicks\":-1}"));
		assertThrows(IllegalArgumentException.class, () -> RegressionActionTestSupport.bind(action, "{\"timeoutTicks\":1.5}"));
		assertThrows(IllegalArgumentException.class, () -> RegressionActionTestSupport.bind(action, "{\"timeoutTicks\":\"40\"}"));
		assertThrows(IllegalArgumentException.class, () -> RegressionActionTestSupport.bind(action, "{\"timeoutTicks\":40,\"extra\":true}"));
	}

	@Test
	void clickAndQuickMoveUseStableSlotSemantics() {
		ClickMenuSlotAction click = new ClickMenuSlotAction();
		assertEquals(0, RegressionActionTestSupport.arguments(RegressionActionTestSupport.bind(click, "{}"), ClickMenuSlotAction.Arguments.class).slot());
		assertThrows(IllegalArgumentException.class, () -> RegressionActionTestSupport.bind(click, "{\"slot\": false}"));
		assertThrows(IllegalArgumentException.class, () -> RegressionActionTestSupport.bind(click, "{\"slot\": -1}"));
		assertThrows(IllegalArgumentException.class, () -> RegressionActionTestSupport.bind(click, "{\"slot\": 0.5}"));
		assertThrows(IllegalArgumentException.class, () -> RegressionActionTestSupport.bind(click, "{\"slot\": 0, \"extra\": true}"));

		QuickMovePlayerInventorySlotAction quickMove = new QuickMovePlayerInventorySlotAction();
		assertEquals(9,
				RegressionActionTestSupport
						.arguments(RegressionActionTestSupport.bind(quickMove, "{\"inventorySlot\": 9}"), QuickMovePlayerInventorySlotAction.Arguments.class)
						.inventorySlot());
		assertThrows(IllegalArgumentException.class, () -> RegressionActionTestSupport.bind(quickMove, "{\"inventorySlot\": 8}"));
		assertThrows(IllegalArgumentException.class, () -> RegressionActionTestSupport.bind(quickMove, "{\"inventorySlot\": \"9\"}"));
		assertThrows(IllegalArgumentException.class, () -> RegressionActionTestSupport.bind(quickMove, "{\"inventorySlot\": 9.5}"));
		assertThrows(IllegalArgumentException.class, () -> RegressionActionTestSupport.bind(quickMove, "{\"inventorySlot\": 36}"));
		assertThrows(IllegalArgumentException.class, () -> RegressionActionTestSupport.bind(quickMove, "{\"inventorySlot\": 9, \"extra\": true}"));
	}

	private static void assertNoArguments(RegressionAction action, String id) {
		RegressionActionTestSupport.bind(action, "{}");
		RegressionActionTestSupport.assertMetadata(action, id, Set.of("minecraft:client"));
		assertThrows(IllegalArgumentException.class, () -> RegressionActionTestSupport.bind(action, "{\"unexpected\": true}"));
	}
}
