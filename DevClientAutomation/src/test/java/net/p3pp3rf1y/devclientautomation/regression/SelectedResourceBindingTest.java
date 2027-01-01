package net.p3pp3rf1y.devclientautomation.regression;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SelectedResourceBindingTest {
	private static final String ROOT = "/devclientautomation/regressions/";
	private static final String[] SELECTED = ("""
			backpack-cooking backpack-create-disassembly backpack-menu controller-link controller-manual-deposit linked-storage-action-conformance
			linked-storage-controller-lifecycle linked-storage-fluid-lock linked-storage-inception
			linked-storage-interoperability linked-storage-menu linked-storage-mob-catcher
			linked-storage-resources linked-storage-restart linked-storage-settings moving-linked-storage reliquary-resurrection storage-menu storage-tanks
			storage-tanks-create storage-tanks-inmotion storage-shulker-preview
			""").trim().split("\\s+");

	@Test
	void selectedCatalogRetainsAllUnselectedIndexEntriesAndCases() throws IOException {
		JsonArray index = JsonParser.parseString(resource("index.json")).getAsJsonArray();

		Set<String> entries = new LinkedHashSet<>();
		index.forEach(entry -> entries.add(entry.getAsString()));
		Set<String> unselectedEntries = entries.stream().filter(entry -> Arrays.stream(SELECTED).noneMatch(id -> entry.equals(id + ".json")))
				.collect(Collectors.toSet());
		int backpackCases = JsonParser.parseString(resource("backpack-menu.json")).getAsJsonObject().getAsJsonArray("tests").size();
		int storageCases = JsonParser.parseString(resource("storage-menu.json")).getAsJsonObject().getAsJsonArray("tests").size();

		assertEquals(index.size(), entries.size(), "Duplicate index entries");
		Arrays.stream(SELECTED).forEach(id -> assertTrue(entries.contains(id + ".json"), id));
		assertEquals(Set.of("backpack-sleeping.json", "backpack-filters.json", "backpack-restock.json", "backpack-pickup.json", "backpack-jukebox-death.json",
				"inventory-interactions-keybind.json", "inventory-interactions-layout.json", "item-entity-action-conformance.json", "controller-deposit.json",
				"tier-upgrade-recipes.json", "vanilla-double-chest-upgrade.json", "linked-storage-sorting.json", "backpack-crafting.json",
				"backpack-crafting-multiplayer.json", "backpack-crafting-tweaks.json", "storage-break-drop-limit.json", "jei-recipe-transfer.json",
				"storage-compression.json", "storage-tanks-sable.json", "storage-packed-chest-waterlogging.json", "linked-pump-fluid-transfer.json",
				"item-actions-client.json", "fluid-orientation.json", "reliquary-curios.json"), unselectedEntries);
		assertEquals(46, entries.size());
		assertEquals(22, backpackCases);
		assertEquals(2, storageCases);
	}

	@Test
	void curiosProofIsDedicatedAndTyped() throws IOException {
		RegressionSuite suite = RegressionSuiteParser.parse(JsonParser.parseString(resource("reliquary-curios.json")).getAsJsonObject(),
				new RegressionActionRegistry());
		assertEquals("reliquary-curios", suite.suiteId());
		assertEquals(1, suite.tests().size());
		RegressionTest test = suite.tests().getFirst();
		assertEquals("capabilities-and-worn-cloak", test.id());
		assertEquals(2, test.steps().size());
		assertEquals("fixture.player.setGameMode", test.steps().getFirst().action().action().metadata().id());
		assertEquals("assert.reliquaryCurios", test.steps().getLast().action().action().metadata().id());
	}

	@Test
	void allFrozenSelectedResourcesBindWithExactAuthoredAndExpandedInventory() throws IOException {
		RegressionActionRegistry registry = new RegressionActionRegistry();
		int cases = 0;
		int fixtures = 0;
		int authored = 0;
		int expanded = 0;
		Set<String> selectedCases = new HashSet<>();
		Set<String> usedActions = new HashSet<>();
		for (String id : SELECTED) {
			JsonObject json = JsonParser.parseString(resource(id + ".json")).getAsJsonObject();
			RegressionSuite suite = RegressionSuiteParser.parse(json, registry);
			assertEquals(id, suite.suiteId());
			fixtures += json.has("fixtures") ? json.getAsJsonObject("fixtures").size() : 0;
			Set<String> shared = switch (id) {
				case "backpack-menu" -> Set.of("linked-held-backpack-menu-receives-slot-delta");
				case "storage-menu" -> Set.of("placed-linked-block-open-menu-receives-live-slot-delta");
				default -> null;
			};
			for (var test : json.getAsJsonArray("tests")) {
				String testId = test.getAsJsonObject().get("id").getAsString();
				if (shared != null && !shared.contains(testId)) {
					continue;
				}
				cases++;
				authored += test.getAsJsonObject().getAsJsonArray("steps").size();
				assertTrue(selectedCases.add(id + "/" + testId), id + "/" + testId);
				RegressionTest bound = suite.tests().stream().filter(candidate -> candidate.id().equals(testId)).findFirst().orElseThrow();
				expanded += bound.steps().size();
				bound.steps().forEach(step -> {
					String actionId = step.action().action().metadata().id();
					assertEquals(actionId, registry.require(actionId).metadata().id());
					usedActions.add(actionId);
				});
			}
			if (shared != null) {
				assertTrue(suite.tests().stream().anyMatch(test -> shared.contains(test.id())), id);
			} else {
				assertEquals(json.getAsJsonArray("tests").size(), suite.tests().size(), id);
			}
		}
		assertEquals(22, SELECTED.length);
		assertEquals(37, JsonParser.parseString(resource("storage-tanks.json")).getAsJsonObject().getAsJsonArray("tests").size());
		assertEquals(cases, selectedCases.size());
		assertTrue(cases >= 60);
		assertTrue(fixtures >= 9);
		assertTrue(authored >= 900);
		assertTrue(expanded >= authored);
		registry.testCellSetup().forEach(step -> usedActions.add(step.action().action().metadata().id()));
		assertTrue(registry.all().keySet().containsAll(usedActions), "Selected resources used an unregistered action");
		assertTrue(usedActions.contains("fixture.storage.contentsFilter"), "The manual-deposit source contract must bind its contents-filter action");
	}

	private String resource(String name) throws IOException {
		try (var stream = getClass().getResourceAsStream(ROOT + name)) {
			assertNotNull(stream, name);
			return new String(stream.readAllBytes(), StandardCharsets.UTF_8);
		}
	}
}
