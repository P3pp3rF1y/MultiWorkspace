package net.p3pp3rf1y.devclientautomation.regression;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.p3pp3rf1y.devclientautomation.regression.actions.LazyOptionalRegressionAction;
import net.p3pp3rf1y.devclientautomation.regression.actions.RegressionActionInvocation;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Set;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SableSuiteResourceBindingTest {
	@Test
	void parseBindsIndexedSableSuiteWithSeparateModAndCapabilityRequirements() throws IOException {
		String index = resource("index.json");
		String source = resource("storage-tanks-sable.json");
		RegressionActionRegistry registry = new RegressionActionRegistry();

		RegressionSuite suite = RegressionSuiteParser.parse(source, registry);
		RegressionActionInvocation assemble = suite.tests().stream().filter(test -> test.id().equals("area-empty-unpacked-gold-control")).findFirst()
				.orElseThrow().steps().stream().filter(step -> step.id().equals("assemble")).findFirst().orElseThrow().action();

		assertTrue(JsonParser.parseString(index).getAsJsonArray().asList().stream().anyMatch(entry -> entry.getAsString().equals("storage-tanks-sable.json")));
		assertEquals(Set.of("sable"), suite.requires());
		assertInstanceOf(LazyOptionalRegressionAction.class, assemble.action());
		assertEquals(Set.of("minecraft:client", "sable", DisposableRuntime.CAPABILITY), assemble.dependencies());
	}

	@Test
	void parseRejectsCapabilitiesInExternalModRequirements() {
		String source = """
				{"schemaVersion":2,"suiteId":"invalid-sable-capability","requires":["devclientautomation:disposableRuntime"],
				"isolation":"testCell","tests":[{"id":"case","tags":[],"timeoutTicks":20,
				"steps":[{"id":"item","action":"fixture.tank.item","args":{"item":"sophisticatedstorage:gold_tank"}}]}]}
				""";
		RegressionActionRegistry registry = new RegressionActionRegistry();

		IllegalArgumentException exception = assertThrows(IllegalArgumentException.class, () -> RegressionSuiteParser.parse(source, registry));

		assertTrue(exception.getMessage().contains("optional external mod IDs"));
	}

	@ParameterizedTest(name = "{0}")
	@MethodSource("fullTankCases")
	void parseBindsFullTankCasesWithEverySegmentAndPostAssemblyDropObservation(FullTankParams params) throws IOException {
		JsonObject source = JsonParser.parseString(resource("storage-tanks-sable.json")).getAsJsonObject();
		JsonObject definition = source.getAsJsonArray("tests").asList().stream().map(element -> element.getAsJsonObject())
				.filter(test -> params.id().equals(test.get("id").getAsString())).findFirst().orElseThrow();
		JsonObject item = step(definition, "item").getAsJsonObject("args");
		JsonObject placed = step(definition, "placed").getAsJsonObject("args");
		JsonObject assemble = step(definition, "assemble");
		JsonObject moved = step(definition, "moved-without-drops");
		JsonObject assertion = moved.getAsJsonObject("args");

		RegressionSuite suite = RegressionSuiteParser.parse(source, new RegressionActionRegistry());
		RegressionPreflight.validateValues(suite.tests().stream().filter(test -> params.id().equals(test.id())).findFirst().orElseThrow());

		assertEquals(params.height(), item.get("height").getAsInt());
		assertEquals("minecraft:lava", item.get("fluid").getAsString());
		assertEquals(params.amount(), item.get("amount").getAsInt());
		assertEquals(params.height(), placed.get("height").getAsInt());
		assertEquals(params.amount(), placed.get("amount").getAsInt());
		assertEquals(params.amount(), placed.get("capacity").getAsInt());
		assertEquals(params.assemblyAction(), assemble.get("action").getAsString());
		assertEquals(params.assemblyCapacity(),
				assemble.getAsJsonObject("args").get(params.assemblyAction().equals("sable.assembleArea") ? "height" : "capacity").getAsInt());
		assertEquals("assert.sableTank", moved.get("action").getAsString());
		assertEquals(params.height(), assertion.get("tankCount").getAsInt());
		assertEquals(params.height(), assertion.get("height").getAsInt());
		assertEquals("minecraft:lava", assertion.get("fluidType").getAsString());
		assertEquals(params.amount(), assertion.get("fluid").getAsInt());
		assertEquals(params.amount(), assertion.get("capacity").getAsInt());
		assertEquals(0, assertion.get("extraTankItems").getAsInt());
		assertEquals(20, assertion.get("observationTicks").getAsInt());
	}

	private static JsonObject step(JsonObject test, String id) {
		return test.getAsJsonArray("steps").asList().stream().map(element -> element.getAsJsonObject())
				.filter(candidate -> id.equals(candidate.get("id").getAsString())).findFirst().orElseThrow();
	}

	private static Stream<FullTankParams> fullTankCases() {
		return Stream.of(new FullTankParams("area-two-high-gold-full-lava-no-extra-drops", 2, 64000, "sable.assembleArea", 2),
				new FullTankParams("connected-two-high-gold-full-lava-no-extra-drops", 2, 64000, "sable.assembleConnected", 3),
				new FullTankParams("area-three-high-gold-full-lava-no-extra-drops", 3, 96000, "sable.assembleArea", 3),
				new FullTankParams("connected-three-high-gold-full-lava-no-extra-drops", 3, 96000, "sable.assembleConnected", 4));
	}

	private record FullTankParams(String id, int height, int amount, String assemblyAction, int assemblyCapacity) {
		@Override
		public String toString() {
			return id;
		}
	}

	private String resource(String name) throws IOException {
		try (InputStream stream = getClass().getResourceAsStream("/devclientautomation/regressions/" + name)) {
			assertTrue(stream != null, name);
			return new String(stream.readAllBytes(), StandardCharsets.UTF_8);
		}
	}
}
