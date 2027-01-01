package net.p3pp3rf1y.devclientautomation.regression.actions;

import com.google.gson.JsonParser;
import net.p3pp3rf1y.devclientautomation.regression.RegressionActionRegistry;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import java.util.List;
import java.util.Set;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TankActionBindingTest {
	private static final RegressionActionRegistry REGISTRY = new RegressionActionRegistry();

	@ParameterizedTest
	@MethodSource("validBindings")
	void bindAcceptsKnownTankActionArguments(Binding params) {
		RegressionAction action = REGISTRY.require(params.id());
		if (!params.id().equals("menu.clickStorageSlot")) {
			assertInstanceOf(LazyOptionalRegressionAction.class, action);
		}
		assertNotNull(action.bind(JsonParser.parseString(params.json()).getAsJsonObject(), params.id()));
	}

	@ParameterizedTest
	@MethodSource("invalidBindings")
	void bindRejectsUnknownOrMalformedTankActionArguments(Binding params) {
		RegressionAction action = REGISTRY.require(params.id());
		assertThrows(IllegalArgumentException.class, () -> action.bind(JsonParser.parseString(params.json()).getAsJsonObject(), params.id()));
	}

	@Test
	void bindTankFluidPreservesRelativeTargetExpectedAmountAndSimulation() {
		String json = "{\"offset\":[0,4,0],\"face\":\"north\",\"amount\":1000,\"expected\":0,\"simulate\":true}";
		RegressionActionInvocation invocation = REGISTRY.require("capability.tankFluid").bind(JsonParser.parseString(json).getAsJsonObject(), "tank fluid");
		assertEquals("capability.tankFluid", invocation.action().metadata().id());
		assertEquals("2", invocation.action().metadata().revision());
		assertTrue(invocation.dependencies().contains("sophisticatedstorage"));
	}

	@Test
	void optionalCreateTankActionsRejectMalformedArgumentsWithoutLoadingCreate() {
		for (String arguments : List.of("{\"saveAs\":\"rig\",\"mask\":32,\"axis\":\"y\"}", "{\"saveAs\":\"rig\",\"mask\":1,\"axis\":\"diagonal\"}",
				"{\"saveAs\":\"rig\",\"mask\":0,\"axis\":\"y\"}"))
			assertThrows(IllegalArgumentException.class,
					() -> REGISTRY.require("fixture.create.tankRig").bind(JsonParser.parseString(arguments).getAsJsonObject(), "rig"));
		for (String arguments : List.of("{\"ref\":\"tank\"}", "{\"ref\":\"tank\",\"angle\":45}", "{\"ref\":\"tank\",\"angle\":-90}"))
			assertThrows(IllegalArgumentException.class,
					() -> REGISTRY.require("create.rotateTank").bind(JsonParser.parseString(arguments).getAsJsonObject(), "rotation"));
		assertThrows(IllegalArgumentException.class, () -> REGISTRY.require("assert.createTankPartition")
				.bind(JsonParser.parseString("{\"ref\":\"tank\",\"phase\":\"unknown\"}").getAsJsonObject(), "partition"));
		assertThrows(IllegalArgumentException.class, () -> REGISTRY.require("capability.mountedTankFluid")
				.bind(JsonParser.parseString("{\"ref\":\"tank\",\"mode\":\"fill\",\"fluid\":\"minecraft:water\",\"amount\":1}").getAsJsonObject(), "transfer"));
	}

	@Test
	void rigAssemblyAndPlacementDeclareDistinctTypedValueFlows() {
		RegressionActionInvocation rig = REGISTRY.require("fixture.create.tankRig")
				.bind(JsonParser.parseString("{\"saveAs\":\"rig\",\"mask\":21,\"axis\":\"y\"}").getAsJsonObject(), "rig");
		RegressionActionInvocation assembly = REGISTRY.require("create.assembleTank")
				.bind(JsonParser.parseString("{\"ref\":\"rig\",\"saveAs\":\"tank\"}").getAsJsonObject(), "assembly");
		RegressionActionInvocation rejected = REGISTRY.require("player.placeMovingStorage")
				.bind(JsonParser.parseString("{\"kind\":\"boat\",\"accepted\":false}").getAsJsonObject(), "placement");

		assertInstanceOf(LazyOptionalRegressionAction.class, rig.action());
		assertEquals(RegressionValueContract.producing("rig", RegressionValueTypes.TANK_RIG), rig.values());
		assertEquals(RegressionValueContract.consuming("rig", RegressionValueTypes.TANK_RIG)
				.and(RegressionValueContract.producing("tank", RegressionValueTypes.MOUNTED_TANK)), assembly.values());
		assertEquals(RegressionValueContract.EMPTY, rejected.values());
		assertThrows(IllegalArgumentException.class, () -> REGISTRY.require("player.placeMovingStorage")
				.bind(JsonParser.parseString("{\"kind\":\"boat\",\"accepted\":false,\"saveAs\":\"tank\"}").getAsJsonObject(), "placement"));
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
		return Stream.of(new Binding("menu.clickTankGauge", "{}"),
				new Binding("menu.clickStorageSlot", "{\"area\":\"extra\",\"slot\":2,\"click\":\"quickMove\"}"),
				new Binding("menu.clickStorageSlot", "{\"area\":\"upgrade\",\"click\":\"doubleClick\"}"),
				new Binding("assert.tankMenu",
						"{\"area\":\"upgrade\",\"slot\":0,\"item\":\"sophisticatedstorage:stack_upgrade_tier_1\",\"fluid\":\"minecraft:water\"}"),
				new Binding("assert.tank", "{\"cursorItem\":\"minecraft:bucket\",\"containerSlot\":3,\"containerItem\":\"minecraft:experience_bottle\"}"),
				new Binding("menu.clickPumpControl", "{\"control\":\"input\"}"), new Binding("menu.clickPumpControl", "{\"control\":\"hand\",\"upgrade\":1}"),
				new Binding("diagnostic.screenshot", "{\"name\":\"tank-menu\"}"), new Binding("fixture.tank.spawnExperience", "{\"experience\":5}"),
				new Binding("world.removeTargetBlock", "{\"offset\":[0,1,0],\"mode\":\"explosion\"}"), new Binding("fixture.tank.recoverDrop", "{}"),
				new Binding("fixture.tank.reload", "{\"offset\":[0,2,0]}"), new Binding("fixture.tank.reload", "{\"offset\":[0,2,0],\"sneaking\":true}"),
				new Binding("assert.tank", "{\"present\":false,\"tankDrops\":1,\"droppedHeight\":5,\"droppedUpgrades\":2}"),
				new Binding("assert.tank", "{\"droppedFluid\":20000,\"droppedFluidType\":\"minecraft:water\"}"),
				new Binding("assert.tank", "{\"droppedPacked\":0}"), new Binding("fixture.storage.dropPacked", "{\"enabled\":true}"),
				new Binding("fixture.storage.dropPacked", "{\"enabled\":false}"),
				new Binding("player.useTankSegment", "{\"offset\":[0,2,0],\"face\":\"west\"}"),
				new Binding("capability.tankFluid", "{\"offset\":[0,4,0],\"face\":\"north\",\"amount\":1000,\"expected\":0,\"simulate\":true}"));
	}

	private static Stream<Binding> invalidBindings() {
		return Stream.of(new Binding("menu.clickTankGauge", "{\"fill\":true}"), new Binding("assert.tank", "{\"containerSlot\":4}"),
				new Binding("menu.clickStorageSlot", "{\"area\":\"upgrade\",\"click\":\"pickupAll\"}"),
				new Binding("menu.clickStorageSlot", "{\"area\":\"player\",\"slot\":36,\"click\":\"doubleClick\"}"),
				new Binding("assert.tankMenu", "{\"area\":\"extra\",\"slot\":4,\"item\":\"minecraft:air\"}"),
				new Binding("assert.tankMenu", "{\"area\":\"unknown\",\"slot\":0,\"item\":\"minecraft:air\"}"),
				new Binding("assert.tankMenu", "{\"slot\":0,\"item\":\"minecraft:air\",\"fluid\":1}"),
				new Binding("menu.clickPumpControl", "{\"control\":\"unknown\"}"),
				new Binding("menu.clickPumpControl", "{\"control\":\"world\",\"upgrade\":-1}"),
				new Binding("diagnostic.screenshot", "{\"name\":\"../escape\"}"), new Binding("diagnostic.screenshot", "{}"),
				new Binding("fixture.tank.spawnExperience", "{\"experience\":0}"), new Binding("fixture.tank.spawnExperience", "{\"experience\":101}"),
				new Binding("fixture.tank.spawnExperience", "{\"amount\":5}"), new Binding("world.removeTargetBlock", "{\"mode\":\"erase\"}"),
				new Binding("world.removeTargetBlock", "{\"offset\":[0,1]}"), new Binding("fixture.tank.recoverDrop", "{\"fluid\":1000}"),
				new Binding("fixture.tank.reload", "{\"offset\":[0,1]}"), new Binding("capability.tankFluid", "{\"amount\":0}"),
				new Binding("capability.tankFluid", "{\"amount\":1,\"expected\":-1}"),
				new Binding("capability.tankFluid", "{\"amount\":1,\"face\":\"diagonal\"}"),
				new Binding("capability.tankFluid", "{\"amount\":1,\"simulate\":\"true\"}"),
				new Binding("capability.tankFluid", "{\"amount\":1,\"fluid\":\"not a resource id\"}"),
				new Binding("capability.tankFluid", "{\"amount\":1,\"fluid\":3}"), new Binding("assert.tank", "{\"amount\":-1}"),
				new Binding("assert.tank", "{\"droppedPacked\":-1}"), new Binding("fixture.storage.dropPacked", "{\"enabled\":\"true\"}"),
				new Binding("fixture.storage.dropPacked", "{\"unknown\":true}"), new Binding("assert.tank", "{\"present\":\"false\"}"),
				new Binding("assert.tank", "{\"droppedFluidType\":1000}"), new Binding("player.useTankSegment", "{\"offset\":[0,1]}"),
				new Binding("player.useTankSegment", "{\"face\":\"diagonal\"}"), new Binding("player.useTankSegment", "{\"pack\":true}"));
	}

	private record Binding(String id, String json) {
	}
}
