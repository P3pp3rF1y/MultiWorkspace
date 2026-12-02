package net.p3pp3rf1y.devclientautomation.regression;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.core.BlockPos;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashSet;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;

class SableConnectedSuiteFixtureTest {
	@ParameterizedTest(name = "{0}")
	@CsvSource({"connected-empty-unpacked-gold-control,2", "connected-two-high-gold-lava-preserves-fluid,3",
			"connected-two-high-gold-full-lava-no-extra-drops,3", "connected-three-high-gold-full-lava-no-extra-drops,4"})
	void parseBindsConnectedCasesWithIsolatedDirectSupport(String testId, int capacity) throws IOException {
		JsonObject source = JsonParser.parseString(resource("storage-tanks-sable.json")).getAsJsonObject();
		JsonObject definition = test(source, testId);

		RegressionSuiteParser.parse(source, new RegressionActionRegistry());

		assertConnectedFixture(definition, capacity);
	}

	private static JsonObject test(JsonObject source, String id) {
		for (JsonElement element : source.getAsJsonArray("tests")) {
			JsonObject test = element.getAsJsonObject();
			if (id.equals(test.get("id").getAsString())) {
				return test;
			}
		}
		throw new AssertionError("Missing connected Sable case " + id);
	}

	private static void assertConnectedFixture(JsonObject test, int capacity) {
		BlockPos standing = BlockPos.ZERO;
		BlockPos fixtureOrigin = standing.south(2);
		BlockPos target = standing.east(2);
		Set<BlockPos> isolated = new LinkedHashSet<>();
		JsonObject placement = null;
		JsonObject assembly = null;
		for (JsonElement element : test.getAsJsonArray("steps")) {
			JsonObject step = element.getAsJsonObject();
			String action = step.get("action").getAsString();
			JsonObject args = step.has("args") ? step.getAsJsonObject("args") : new JsonObject();
			if ("fixture.block.set".equals(action) && "minecraft:air".equals(args.get("block").getAsString())) {
				JsonArray offset = args.getAsJsonArray("offset");
				isolated.add(fixtureOrigin.offset(offset.get(0).getAsInt(), offset.get(1).getAsInt(), offset.get(2).getAsInt()));
			} else if ("player.placeHeldBlock".equals(action)) {
				placement = args;
			} else if ("sable.assembleConnected".equals(action)) {
				assembly = args;
			}
		}

		assertEquals(supportNeighbors(target), isolated);
		assertFalse(isolated.contains(target.below()), "direct tank support must remain");
		assertFalse(isolated.contains(standing.below()), "player support must remain");
		assertNotNull(placement, "tank placement step must exist");
		assertNotNull(assembly, "connected assembly step must exist");
		assertEquals(0, placement.size(), "tank must be placed at the test target");
		assertEquals(capacity, assembly.get("capacity").getAsInt());
	}

	private static Set<BlockPos> supportNeighbors(BlockPos target) {
		Set<BlockPos> positions = new LinkedHashSet<>();
		for (int x = -1; x <= 1; x++) {
			for (int z = -1; z <= 1; z++) {
				if (x != 0 || z != 0) {
					positions.add(target.offset(x, -1, z));
				}
			}
		}
		return positions;
	}

	private String resource(String name) throws IOException {
		try (InputStream stream = getClass().getResourceAsStream("/devclientautomation/regressions/" + name)) {
			if (stream == null) {
				throw new IOException("Missing regression resource " + name);
			}
			return new String(stream.readAllBytes(), StandardCharsets.UTF_8);
		}
	}
}
