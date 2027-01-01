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

class TankActionBindingTest {
	@ParameterizedTest
	@MethodSource("validBindings")
	void bindAcceptsKnownTankActionArguments(Binding params) {
		RegressionAction action = new RegressionActionRegistry().require(params.action());
		assertNotNull(action.bind(JsonParser.parseString(params.json()).getAsJsonObject(), params.action()));
	}

	@ParameterizedTest
	@MethodSource("invalidBindings")
	void bindRejectsUnknownOrMalformedTankActionArguments(Binding params) {
		RegressionAction action = new RegressionActionRegistry().require(params.action());
		assertThrows(IllegalArgumentException.class, () -> action.bind(JsonParser.parseString(params.json()).getAsJsonObject(), params.action()));
	}

	@Test
	void bindTankFluidPreservesRelativeTargetExpectedAmountAndSimulation() {
		var action = new RegressionActionRegistry().require("capability.tankFluid");
		var arguments = JsonParser.parseString("{\"offset\":[0,4,0],\"face\":\"north\",\"amount\":1000,\"expected\":0,\"simulate\":true}").getAsJsonObject();
		assertNotNull(action.bind(arguments, "capability.tankFluid"));
		assertEquals(4, arguments.getAsJsonArray("offset").get(1).getAsInt());
		assertEquals(0, arguments.get("expected").getAsInt());
		assertEquals(true, arguments.get("simulate").getAsBoolean());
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
		RegressionActionInvocation rejected = registry.require("player.placeMovingStorage")
				.bind(JsonParser.parseString("{\"kind\":\"boat\",\"accepted\":false}").getAsJsonObject(), "placement");

		assertInstanceOf(LazyOptionalRegressionAction.class, rig.action());
		assertEquals(RegressionValueContract.producing("rig", RegressionValueTypes.TANK_RIG), rig.values());
		assertEquals(RegressionValueContract.consuming("rig", RegressionValueTypes.TANK_RIG)
				.and(RegressionValueContract.producing("tank", RegressionValueTypes.MOUNTED_TANK)), assembly.values());
		assertEquals(RegressionValueContract.EMPTY, rejected.values());
		assertThrows(IllegalArgumentException.class, () -> registry.require("player.placeMovingStorage")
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
		return Stream.of(new Binding("menu.clickTankGauge", "{}"), new Binding("fixture.storage.dropPacked", "{\"enabled\":true}"),
				new Binding("fixture.storage.dropPacked", "{\"enabled\":false}"),
				new Binding("assert.tank", "{\"present\":false,\"tankDrops\":1,\"droppedPacked\":0}"),
				new Binding("menu.clickStorageSlot", "{\"area\":\"extra\",\"slot\":2,\"click\":\"quickMove\"}"),
				new Binding("menu.clickStorageSlot", "{\"area\":\"upgrade\",\"click\":\"doubleClick\"}"),
				new Binding("assert.tankMenu",
						"{\"area\":\"upgrade\",\"slot\":0,\"item\":\"sophisticatedstorage:stack_upgrade_tier_1\",\"fluid\":\"minecraft:water\"}"),
				new Binding("assert.tank", "{\"cursorItem\":\"minecraft:bucket\",\"containerSlot\":3,\"containerItem\":\"minecraft:experience_bottle\"}"),
				new Binding("menu.clickPumpControl", "{\"control\":\"input\"}"), new Binding("menu.clickPumpControl", "{\"control\":\"hand\",\"upgrade\":1}"),
				new Binding("diagnostic.screenshot", "{\"name\":\"tank-menu\"}"), new Binding("fixture.tank.spawnExperience", "{\"experience\":5}"),
				new Binding("world.removeTargetBlock", "{\"offset\":[0,1,0],\"mode\":\"explosion\"}"), new Binding("fixture.tank.recoverDrop", "{}"),
				new Binding("fixture.tank.reload", "{\"offset\":[0,2,0]}"),
				new Binding("assert.tank", "{\"present\":false,\"tankDrops\":1,\"droppedHeight\":5,\"droppedUpgrades\":2}"),
				new Binding("assert.tank", "{\"droppedFluid\":20000,\"droppedFluidType\":\"minecraft:water\"}"),
				new Binding("player.useTankSegment", "{\"offset\":[0,2,0],\"face\":\"west\"}"));
	}

	private static Stream<Binding> invalidBindings() {
		return Stream.of(new Binding("menu.clickTankGauge", "{\"fill\":true}"), new Binding("assert.tank", "{\"containerSlot\":4}"),
				new Binding("menu.clickStorageSlot", "{\"area\":\"upgrade\",\"click\":\"pickupAll\"}"),
				new Binding("menu.clickStorageSlot", "{\"area\":\"player\",\"slot\":36,\"click\":\"doubleClick\"}"),
				new Binding("assert.tankMenu", "{\"area\":\"extra\",\"slot\":4,\"item\":\"minecraft:air\"}"),
				new Binding("assert.tankMenu", "{\"area\":\"unknown\",\"slot\":0,\"item\":\"minecraft:air\"}"),
				new Binding("assert.tankMenu", "{\"slot\":0,\"item\":\"minecraft:air\",\"fluid\":1}"),
				new Binding("fixture.storage.dropPacked", "{\"enabled\":\"true\"}"), new Binding("fixture.storage.dropPacked", "{\"unknown\":true}"),
				new Binding("assert.tank", "{\"droppedPacked\":-1}"), new Binding("menu.clickPumpControl", "{\"control\":\"unknown\"}"),
				new Binding("menu.clickPumpControl", "{\"control\":\"world\",\"upgrade\":-1}"),
				new Binding("diagnostic.screenshot", "{\"name\":\"../escape\"}"), new Binding("diagnostic.screenshot", "{}"),
				new Binding("fixture.tank.spawnExperience", "{\"experience\":0}"), new Binding("fixture.tank.spawnExperience", "{\"experience\":101}"),
				new Binding("fixture.tank.spawnExperience", "{\"amount\":5}"), new Binding("world.removeTargetBlock", "{\"mode\":\"erase\"}"),
				new Binding("world.removeTargetBlock", "{\"offset\":[0,1]}"), new Binding("fixture.tank.recoverDrop", "{\"fluid\":1000}"),
				new Binding("fixture.tank.reload", "{\"offset\":[0,1]}"), new Binding("capability.tankFluid", "{\"amount\":0}"),
				new Binding("capability.tankFluid", "{\"amount\":1,\"expected\":-1}"),
				new Binding("capability.tankFluid", "{\"amount\":1,\"face\":\"diagonal\"}"),
				new Binding("capability.tankFluid", "{\"amount\":1,\"simulate\":\"true\"}"), new Binding("assert.tank", "{\"amount\":-1}"),
				new Binding("assert.tank", "{\"present\":\"false\"}"), new Binding("assert.tank", "{\"droppedFluidType\":1000}"),
				new Binding("player.useTankSegment", "{\"offset\":[0,1]}"), new Binding("player.useTankSegment", "{\"face\":\"diagonal\"}"),
				new Binding("player.useTankSegment", "{\"pack\":true}"), new Binding("fixture.tank.item", "{\"height\":6}"),
				new Binding("fixture.tank.item", "{\"vehicle\":\"llama\"}"),
				new Binding("capability.tankFluid", "{\"moving\":\"tank\",\"offset\":[0,1,0],\"amount\":1}"),
				new Binding("assert.tankMenu", "{\"slot\":4,\"item\":\"minecraft:bucket\"}"));
	}

	private record Binding(String action, String json) {
	}
}
