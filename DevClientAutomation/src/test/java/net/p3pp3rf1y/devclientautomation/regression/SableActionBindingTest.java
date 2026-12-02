package net.p3pp3rf1y.devclientautomation.regression;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.p3pp3rf1y.devclientautomation.regression.actions.LazyOptionalRegressionAction;
import net.p3pp3rf1y.devclientautomation.regression.actions.RegressionActionInvocation;
import net.p3pp3rf1y.devclientautomation.regression.actions.RegressionValueContract;
import net.p3pp3rf1y.devclientautomation.regression.actions.RegressionValueTypes;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.Set;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SableActionBindingTest {
	@Test
	void bindCreatesLazyAreaActionAndTypedOutputWithoutLoadingSable() {
		RegressionActionRegistry registry = new RegressionActionRegistry();

		RegressionActionInvocation area = registry.require("sable.assembleArea")
				.bind(JsonParser.parseString("{\"saveAs\":\"sublevel\",\"height\":2}").getAsJsonObject(), "area");

		assertInstanceOf(LazyOptionalRegressionAction.class, area.action());
		assertEquals(RegressionValueContract.producing("sublevel", RegressionValueTypes.SABLE_SUB_LEVEL), area.values());
	}

	@Test
	void bindCreatesLazyTankAssertionAndTypedInputWithoutLoadingSable() {
		RegressionActionRegistry registry = new RegressionActionRegistry();

		RegressionActionInvocation assertion = registry.require("assert.sableTank").bind(JsonParser.parseString(
				"{\"ref\":\"sublevel\",\"tankCount\":2,\"height\":2,\"fluidType\":\"minecraft:empty\",\"fluid\":0,\"capacity\":64000,\"extraTankItems\":0}")
				.getAsJsonObject(), "assertion");

		assertInstanceOf(LazyOptionalRegressionAction.class, assertion.action());
		assertEquals(RegressionValueContract.consuming("sublevel", RegressionValueTypes.SABLE_SUB_LEVEL), assertion.values());
	}

	@ParameterizedTest
	@ValueSource(ints = {0, 20})
	void bindAcceptsTankAssertionObservationWindowWithoutLoadingSable(int ticks) {
		RegressionActionRegistry registry = new RegressionActionRegistry();
		JsonObject arguments = JsonParser.parseString(
				"{\"ref\":\"sublevel\",\"tankCount\":3,\"height\":3,\"fluidType\":\"minecraft:lava\",\"fluid\":96000,\"capacity\":96000,\"extraTankItems\":0}")
				.getAsJsonObject();
		arguments.addProperty("observationTicks", ticks);

		RegressionActionInvocation assertion = registry.require("assert.sableTank").bind(arguments, "assertion");

		assertInstanceOf(LazyOptionalRegressionAction.class, assertion.action());
		assertEquals(RegressionValueContract.consuming("sublevel", RegressionValueTypes.SABLE_SUB_LEVEL), assertion.values());
	}

	@Test
	void bindCreatesLazyConnectedActionWithTypedOutputAndDisposableDependency() {
		RegressionActionRegistry registry = new RegressionActionRegistry();

		RegressionActionInvocation connected = registry.require("sable.assembleConnected")
				.bind(JsonParser.parseString("{\"saveAs\":\"connected\",\"capacity\":2}").getAsJsonObject(), "connected");

		assertInstanceOf(LazyOptionalRegressionAction.class, connected.action());
		assertEquals(Set.of("minecraft:client", "sable", DisposableRuntime.CAPABILITY), connected.action().metadata().dependencies());
		assertEquals(RegressionValueContract.producing("connected", RegressionValueTypes.SABLE_SUB_LEVEL), connected.values());
	}

	@ParameterizedTest(name = "{0}")
	@MethodSource("invalidBindings")
	void bindRejectsInvalidSableArgumentsWithoutLoadingSable(BindingParams params) {
		RegressionActionRegistry registry = new RegressionActionRegistry();
		JsonObject arguments = JsonParser.parseString(params.json()).getAsJsonObject();

		IllegalArgumentException exception = assertThrows(IllegalArgumentException.class, () -> registry.require(params.action()).bind(arguments, "sable"));

		assertTrue(exception.getMessage().contains(params.diagnostic()), exception.getMessage());
	}

	@Test
	void validateValuesRejectsDuplicateSableSaveAs() {
		RegressionTest test = parse("""
				{"id":"first","action":"sable.assembleArea","args":{"saveAs":"sublevel","height":1}},
				{"id":"second","action":"sable.assembleConnected","args":{"saveAs":"sublevel","capacity":2}}
				""");

		IllegalArgumentException exception = assertThrows(IllegalArgumentException.class, () -> RegressionPreflight.validateValues(test));

		assertTrue(exception.getMessage().contains("duplicate producer for sublevel"));
	}

	@Test
	void validateValuesRejectsWrongSableReferenceType() {
		RegressionTest test = parse(
				"""
						{"id":"other","action":"fixture.entity.spawnPig","args":{"saveAs":"sublevel"}},
						{"id":"assert","action":"assert.sableTank","args":{"ref":"sublevel","tankCount":1,"height":1,"fluidType":"minecraft:empty","fluid":0,"capacity":32000,"extraTankItems":0}}
						""");

		IllegalArgumentException exception = assertThrows(IllegalArgumentException.class, () -> RegressionPreflight.validateValues(test));

		assertTrue(exception.getMessage().contains("sublevel requires earlier " + RegressionValueTypes.SABLE_SUB_LEVEL));
		assertTrue(exception.getMessage().contains("observed " + RegressionValueTypes.UUID));
	}

	private static Stream<BindingParams> invalidBindings() {
		return Stream.of(
				new BindingParams("area unknown field", "sable.assembleArea", "{\"saveAs\":\"sublevel\",\"height\":1,\"unknown\":true}",
						"Unsupported argument unknown"),
				new BindingParams("area non-string output", "sable.assembleArea", "{\"saveAs\":1,\"height\":1}", "Argument saveAs"),
				new BindingParams("area malformed output name", "sable.assembleArea", "{\"saveAs\":\"Bad Name\",\"height\":1}",
						"value name must be a lower-case identifier"),
				new BindingParams("area zero height", "sable.assembleArea", "{\"saveAs\":\"sublevel\",\"height\":0}", "Argument height"),
				new BindingParams("connected zero capacity", "sable.assembleConnected", "{\"saveAs\":\"connected\",\"capacity\":0}", "Argument capacity"),
				new BindingParams("connected non-string output", "sable.assembleConnected", "{\"saveAs\":1,\"capacity\":1}", "Argument saveAs"),
				new BindingParams("assertion malformed reference", "assert.sableTank",
						"{\"ref\":\"Bad Name\",\"tankCount\":1,\"height\":1,\"fluidType\":\"minecraft:empty\",\"fluid\":0,\"capacity\":32000,\"extraTankItems\":0}",
						"value name must be a lower-case identifier"),
				new BindingParams("assertion non-string fluid type", "assert.sableTank",
						"{\"ref\":\"sublevel\",\"tankCount\":1,\"height\":1,\"fluidType\":1,\"fluid\":0,\"capacity\":32000,\"extraTankItems\":0}",
						"Argument fluidType"),
				new BindingParams("assertion negative fluid", "assert.sableTank",
						"{\"ref\":\"sublevel\",\"tankCount\":1,\"height\":1,\"fluidType\":\"minecraft:empty\",\"fluid\":-1,\"capacity\":32000,\"extraTankItems\":0}",
						"Argument fluid"),
				new BindingParams("assertion negative observation window", "assert.sableTank",
						"{\"ref\":\"sublevel\",\"tankCount\":1,\"height\":1,\"fluidType\":\"minecraft:empty\",\"fluid\":0,\"capacity\":32000,\"extraTankItems\":0,\"observationTicks\":-1}",
						"Argument observationTicks"),
				new BindingParams("assertion non-integer observation window", "assert.sableTank",
						"{\"ref\":\"sublevel\",\"tankCount\":1,\"height\":1,\"fluidType\":\"minecraft:empty\",\"fluid\":0,\"capacity\":32000,\"extraTankItems\":0,\"observationTicks\":1.5}",
						"Argument observationTicks"));
	}

	private static RegressionTest parse(String steps) {
		return RegressionSuiteParser.parse("{\"schemaVersion\":2,\"suiteId\":\"sable-test\",\"requires\":[],\"isolation\":\"testCell\",\"tests\":["
				+ "{\"id\":\"case\",\"tags\":[],\"timeoutTicks\":20,\"steps\":[" + steps + "]}]}", new RegressionActionRegistry()).tests().getFirst();
	}

	private record BindingParams(String description, String action, String json, String diagnostic) {
		@Override
		public String toString() {
			return description;
		}
	}
}
