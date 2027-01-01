package net.p3pp3rf1y.devclientautomation.regression.actions;

import com.google.gson.JsonParser;
import net.p3pp3rf1y.devclientautomation.regression.RegressionActionRegistry;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import java.util.List;
import java.util.Set;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

class TankActionBindingTest {
	@ParameterizedTest
	@MethodSource("validBindings")
	void bindAcceptsKnownTankActionArguments(Binding params) {
		RegressionAction action = params.action();

		BoundRegressionAction<?> bound = RegressionActionTestSupport.bind(action, params.json());

		assertNotNull(bound);
	}

	@ParameterizedTest
	@MethodSource("invalidBindings")
	void bindRejectsUnknownOrMalformedTankActionArguments(Binding params) {
		RegressionAction action = params.action();

		assertThrows(IllegalArgumentException.class, () -> RegressionActionTestSupport.bind(action, params.json()));
	}

	@Test
	void bindTankFluidPreservesRelativeTargetExpectedAmountAndSimulation() {
		var action = new TankFluidTransferAction();
		String json = "{\"offset\":[0,4,0],\"face\":\"north\",\"amount\":1000,\"expected\":0,\"simulate\":true}";

		TankFluidTransferAction.Arguments args = RegressionActionTestSupport.arguments(RegressionActionTestSupport.bind(action, json),
				TankFluidTransferAction.Arguments.class);

		assertEquals(4, args.y());
		assertEquals(0, args.expected());
		assertTrue(args.simulate());
	}

	@Test
	void optionalCreateTankActionsRejectMalformedArgumentsWithoutLoadingCreate() {
		RegressionActionRegistry registry = new RegressionActionRegistry();
		for (String arguments : List.of("{\"saveAs\":\"rig\",\"mask\":32,\"axis\":\"y\"}", "{\"saveAs\":\"rig\",\"mask\":1,\"axis\":\"diagonal\"}",
				"{\"saveAs\":\"rig\",\"mask\":0,\"axis\":\"y\"}")) {
			assertThrows(IllegalArgumentException.class,
					() -> registry.require("fixture.create.tankRig").bind(JsonParser.parseString(arguments).getAsJsonObject(), "rig"));
		}
		for (String arguments : List.of("{\"ref\":\"tank\"}", "{\"ref\":\"tank\",\"angle\":45}", "{\"ref\":\"tank\",\"angle\":-90}")) {
			assertThrows(IllegalArgumentException.class,
					() -> registry.require("create.rotateTank").bind(JsonParser.parseString(arguments).getAsJsonObject(), "rotation"));
		}
		assertThrows(IllegalArgumentException.class, () -> registry.require("assert.createTankPartition")
				.bind(JsonParser.parseString("{\"ref\":\"tank\",\"phase\":\"unknown\"}").getAsJsonObject(), "partition"));
		assertThrows(IllegalArgumentException.class, () -> registry.require("capability.mountedTankFluid")
				.bind(JsonParser.parseString("{\"ref\":\"tank\",\"mode\":\"fill\",\"fluid\":\"minecraft:water\",\"amount\":1}").getAsJsonObject(), "transfer"));
	}

	@Test
	void rigAssemblyAndPlacementDeclareDistinctTypedValueFlows() {
		RegressionActionRegistry registry = new RegressionActionRegistry();
		RegressionActionInvocation rig = registry.require("fixture.create.tankRig")
				.bind(JsonParser.parseString("{\"saveAs\":\"rig\",\"mask\":21,\"axis\":\"y\"}").getAsJsonObject(), "rig");
		RegressionActionInvocation assembly = registry.require("create.assembleTank")
				.bind(JsonParser.parseString("{\"ref\":\"rig\",\"saveAs\":\"tank\"}").getAsJsonObject(), "assembly");
		assertInstanceOf(LazyOptionalRegressionAction.class, rig.action());
		assertEquals(RegressionValueContract.producing("rig", RegressionValueTypes.TANK_RIG), rig.values());
		assertEquals(RegressionValueContract.consuming("rig", RegressionValueTypes.TANK_RIG)
				.and(RegressionValueContract.producing("tank", RegressionValueTypes.MOUNTED_TANK)), assembly.values());
		BoundRegressionAction<?> rejected = RegressionActionTestSupport.bind(new PlaceMovingStorageAction(), "{\"kind\":\"boat\",\"accepted\":false}");
		assertEquals(RegressionValueContract.EMPTY, rejected.values());
		assertThrows(IllegalArgumentException.class,
				() -> RegressionActionTestSupport.bind(new PlaceMovingStorageAction(), "{\"kind\":\"boat\",\"accepted\":false,\"saveAs\":\"tank\"}"));
	}

	@Test
	void carriageFixtureAndCargoActionsBindIndependently() {
		RegressionActionRegistry registry = new RegressionActionRegistry();
		RegressionAction fixture = registry.require("fixture.create.trainRig");
		RegressionAction update = registry.require("fixture.create.updateCarriageCargo");
		RegressionAction depot = registry.require("assert.createCarriageDepot");
		RegressionActionInvocation rig = fixture.bind(JsonParser.parseString("{\"saveAs\":\"rig\"}").getAsJsonObject(), "train rig");
		RegressionActionInvocation assembly = registry.require("create.assembleTrain")
				.bind(JsonParser.parseString("{\"ref\":\"rig\",\"saveAs\":\"carriage\"}").getAsJsonObject(), "assemble train");
		RegressionActionInvocation placeTank = registry.require("fixture.create.placeTrainTank")
				.bind(JsonParser.parseString("{\"ref\":\"rig\",\"saveAs\":\"tank\"}").getAsJsonObject(), "place tank");
		RegressionActionInvocation placeDepot = registry.require("fixture.create.placeTrainDepot")
				.bind(JsonParser.parseString("{\"ref\":\"rig\",\"item\":\"minecraft:copper_ingot\"}").getAsJsonObject(), "place depot");
		RegressionActionInvocation bindTank = registry.require("create.bindTrainTank")
				.bind(JsonParser.parseString("{\"ref\":\"carriage\",\"tank\":\"tank\",\"saveAs\":\"mounted\"}").getAsJsonObject(), "bind tank");
		RegressionActionInvocation mutation = update
				.bind(JsonParser.parseString("{\"ref\":\"carriage\",\"amount\":1000,\"item\":\"minecraft:iron_ingot\"}").getAsJsonObject(), "cargo update");
		RegressionActionInvocation assertion = depot.bind(JsonParser.parseString("{\"ref\":\"carriage\",\"item\":\"minecraft:iron_ingot\"}").getAsJsonObject(),
				"cargo assertion");
		for (RegressionActionInvocation action : List.of(rig, assembly, placeDepot, mutation, assertion)) {
			assertInstanceOf(LazyOptionalRegressionAction.class, action.action());
			assertEquals(Set.of("minecraft:client", "create"), action.dependencies());
		}
		RegressionValueContract fromRig = RegressionValueContract.consuming("rig", RegressionValueTypes.TRAIN_RIG);
		assertEquals(RegressionValueContract.producing("rig", RegressionValueTypes.TRAIN_RIG), rig.values());
		assertEquals(fromRig.and(RegressionValueContract.producing("carriage", RegressionValueTypes.CARRIAGE)), assembly.values());
		assertEquals(fromRig, placeDepot.values());
		assertEquals(fromRig.and(RegressionValueContract.producing("tank", RegressionValueTypes.TANK_RIG)), placeTank.values());
		RegressionValueContract fromCarriage = RegressionValueContract.consuming("carriage", RegressionValueTypes.CARRIAGE);
		assertEquals(fromCarriage.and(RegressionValueContract.consuming("tank", RegressionValueTypes.TANK_RIG))
				.and(RegressionValueContract.producing("mounted", RegressionValueTypes.MOUNTED_TANK)), bindTank.values());
		assertEquals(fromCarriage, mutation.values());
		assertEquals(mutation.values(), assertion.values());
		assertThrows(IllegalArgumentException.class, () -> fixture.bind(JsonParser.parseString("{}").getAsJsonObject(), "train rig"));
		assertThrows(IllegalArgumentException.class,
				() -> bindTank.action().bind(JsonParser.parseString("{\"ref\":\"carriage\",\"saveAs\":\"mounted\"}").getAsJsonObject(), "bind tank"));

		for (String arguments : List.of("{\"ref\":\"tank\",\"item\":\"minecraft:iron_ingot\"}",
				"{\"ref\":\"tank\",\"amount\":0,\"item\":\"minecraft:iron_ingot\"}")) {
			assertThrows(IllegalArgumentException.class, () -> update.bind(JsonParser.parseString(arguments).getAsJsonObject(), "cargo update"));
		}
		assertThrows(IllegalArgumentException.class,
				() -> depot.bind(JsonParser.parseString("{\"ref\":\"tank\",\"item\":\"Invalid:ID\"}").getAsJsonObject(), "cargo assertion"));
	}

	private static Stream<Binding> validBindings() {
		return Stream.of(new Binding(new ClickTankGaugeAction(), "{}"), new Binding(new SetStorageDropPackedAction(), "{\"enabled\":true}"),
				new Binding(new SetStorageDropPackedAction(), "{\"enabled\":false}"),
				new Binding(new AssertTankAction(), "{\"present\":false,\"tankDrops\":1,\"droppedPacked\":0}"),
				new Binding(new ClickStorageMenuSlotAction(), "{\"area\":\"extra\",\"slot\":2,\"click\":\"quickMove\"}"),
				new Binding(new ClickStorageMenuSlotAction(), "{\"area\":\"upgrade\",\"click\":\"doubleClick\"}"),
				new Binding(new AssertTankMenuAction(),
						"{\"area\":\"upgrade\",\"slot\":0,\"item\":\"sophisticatedstorage:stack_upgrade_tier_1\",\"fluid\":\"minecraft:water\"}"),
				new Binding(new AssertTankAction(),
						"{\"cursorItem\":\"minecraft:bucket\",\"containerSlot\":3,\"containerItem\":\"minecraft:experience_bottle\"}"),
				new Binding(new ClickPumpControlAction(), "{\"control\":\"input\"}"),
				new Binding(new ClickPumpControlAction(), "{\"control\":\"hand\",\"upgrade\":1}"),
				new Binding(new CaptureScreenshotAction(), "{\"name\":\"tank-menu\"}"), new Binding(new SpawnTankExperienceAction(), "{\"experience\":5}"),
				new Binding(new RemoveTargetBlockAction(), "{\"offset\":[0,1,0],\"mode\":\"explosion\"}"), new Binding(new RecoverTankDropAction(), "{}"),
				new Binding(new ReloadTankAction(), "{\"offset\":[0,2,0]}"),
				new Binding(new AssertTankAction(), "{\"present\":false,\"tankDrops\":1,\"droppedHeight\":5,\"droppedUpgrades\":2}"),
				new Binding(new AssertTankAction(), "{\"droppedFluid\":20000,\"droppedFluidType\":\"minecraft:water\"}"),
				new Binding(new UseTankSegmentAction(), "{\"offset\":[0,2,0],\"face\":\"west\"}"));
	}

	private static Stream<Binding> invalidBindings() {
		return Stream.of(new Binding(new CreateTankItemAction(), "{\"height\":6}"), new Binding(new CreateTankItemAction(), "{\"vehicle\":\"llama\"}"),
				new Binding(new TankFluidTransferAction(), "{\"moving\":\"tank\",\"offset\":[0,0,0],\"amount\":1}"),
				new Binding(new AssertTankMenuAction(), "{\"slot\":4,\"item\":\"minecraft:bucket\"}"),
				new Binding(new ClickTankGaugeAction(), "{\"fill\":true}"), new Binding(new AssertTankAction(), "{\"containerSlot\":4}"),
				new Binding(new ClickStorageMenuSlotAction(), "{\"area\":\"upgrade\",\"click\":\"pickupAll\"}"),
				new Binding(new ClickStorageMenuSlotAction(), "{\"area\":\"player\",\"slot\":36,\"click\":\"doubleClick\"}"),
				new Binding(new AssertTankMenuAction(), "{\"area\":\"extra\",\"slot\":4,\"item\":\"minecraft:air\"}"),
				new Binding(new AssertTankMenuAction(), "{\"area\":\"unknown\",\"slot\":0,\"item\":\"minecraft:air\"}"),
				new Binding(new AssertTankMenuAction(), "{\"slot\":0,\"item\":\"minecraft:air\",\"fluid\":1}"),
				new Binding(new SetStorageDropPackedAction(), "{\"enabled\":\"true\"}"), new Binding(new SetStorageDropPackedAction(), "{\"unknown\":true}"),
				new Binding(new AssertTankAction(), "{\"droppedPacked\":-1}"), new Binding(new ClickPumpControlAction(), "{\"control\":\"unknown\"}"),
				new Binding(new ClickPumpControlAction(), "{\"control\":\"world\",\"upgrade\":-1}"),
				new Binding(new CaptureScreenshotAction(), "{\"name\":\"../escape\"}"), new Binding(new CaptureScreenshotAction(), "{}"),
				new Binding(new SpawnTankExperienceAction(), "{\"experience\":0}"), new Binding(new SpawnTankExperienceAction(), "{\"experience\":101}"),
				new Binding(new SpawnTankExperienceAction(), "{\"amount\":5}"), new Binding(new RemoveTargetBlockAction(), "{\"mode\":\"erase\"}"),
				new Binding(new RemoveTargetBlockAction(), "{\"offset\":[0,1]}"), new Binding(new RecoverTankDropAction(), "{\"fluid\":1000}"),
				new Binding(new ReloadTankAction(), "{\"offset\":[0,1]}"), new Binding(new TankFluidTransferAction(), "{\"amount\":0}"),
				new Binding(new TankFluidTransferAction(), "{\"amount\":1,\"expected\":-1}"),
				new Binding(new TankFluidTransferAction(), "{\"amount\":1,\"face\":\"diagonal\"}"),
				new Binding(new TankFluidTransferAction(), "{\"amount\":1,\"simulate\":\"true\"}"), new Binding(new AssertTankAction(), "{\"amount\":-1}"),
				new Binding(new AssertTankAction(), "{\"present\":\"false\"}"), new Binding(new AssertTankAction(), "{\"droppedFluidType\":1000}"),
				new Binding(new UseTankSegmentAction(), "{\"offset\":[0,1]}"), new Binding(new UseTankSegmentAction(), "{\"face\":\"diagonal\"}"),
				new Binding(new UseTankSegmentAction(), "{\"pack\":true}"));
	}

	private record Binding(RegressionAction action, String json) {
	}
}
