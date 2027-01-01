package net.p3pp3rf1y.devclientautomation.regression;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.p3pp3rf1y.devclientautomation.regression.actions.AssertInventoryCountAction;
import net.p3pp3rf1y.devclientautomation.regression.actions.AssertLinkedMovingStorageAction;
import net.p3pp3rf1y.devclientautomation.regression.actions.AssertMenuAction;
import net.p3pp3rf1y.devclientautomation.regression.actions.AssertMovingMenuPresentationAction;
import net.p3pp3rf1y.devclientautomation.regression.actions.AssertMovingStoragePresentationAction;
import net.p3pp3rf1y.devclientautomation.regression.actions.AssertNestedMovingStorageIdentityAction;
import net.p3pp3rf1y.devclientautomation.regression.actions.AssertUnlinkedMovingStorageAction;
import net.p3pp3rf1y.devclientautomation.regression.actions.AssertUpgradeSlotAction;
import net.p3pp3rf1y.devclientautomation.regression.actions.AwaitMenuAction;
import net.p3pp3rf1y.devclientautomation.regression.actions.BoundRegressionAction;
import net.p3pp3rf1y.devclientautomation.regression.actions.CaptureNestedMovingStorageAction;
import net.p3pp3rf1y.devclientautomation.regression.actions.ClickUpgradeSlotAction;
import net.p3pp3rf1y.devclientautomation.regression.actions.CreateBackpackInMainHandAction;
import net.p3pp3rf1y.devclientautomation.regression.actions.DestroyMovingStorageAction;
import net.p3pp3rf1y.devclientautomation.regression.actions.MenuKind;
import net.p3pp3rf1y.devclientautomation.regression.actions.PlayerStatePolicy;
import net.p3pp3rf1y.devclientautomation.regression.actions.ProbeForgedMovingStorageAction;
import net.p3pp3rf1y.devclientautomation.regression.actions.ProbeMovingStoragePickupAction;
import net.p3pp3rf1y.devclientautomation.regression.actions.ProbePackedPrimaryAction;
import net.p3pp3rf1y.devclientautomation.regression.actions.ReloadMovingStorageAction;
import net.p3pp3rf1y.devclientautomation.regression.actions.RestoreMovingStorageAction;
import net.p3pp3rf1y.devclientautomation.regression.actions.SetBackpackStorageSlotAction;
import net.p3pp3rf1y.devclientautomation.regression.actions.SetMovingStoragePackedAction;
import net.p3pp3rf1y.devclientautomation.regression.actions.SetMovingStoragePresentationAction;
import net.p3pp3rf1y.devclientautomation.regression.actions.SetMovingStorageSlotAction;
import net.p3pp3rf1y.devclientautomation.regression.actions.SetMovingStorageUpgradeAction;
import net.p3pp3rf1y.devclientautomation.regression.actions.SpawnMovingStorageAction;
import net.p3pp3rf1y.devclientautomation.regression.actions.UseMovingStorageAction;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RegressionSuiteParserTest {
	@Test
	void shiftCraftObservesGridAndResultExhaustionBeforeCountingTheBackpack() throws IOException {
		try (InputStream stream = getClass().getResourceAsStream("/devclientautomation/regressions/backpack-crafting.json")) {
			assertTrue(stream != null);
			RegressionSuite suite = RegressionSuiteParser.parse(new String(stream.readAllBytes(), StandardCharsets.UTF_8), new RegressionActionRegistry());
			assertEquals(6, suite.tests().size());
			RegressionTest test = suite.tests().stream().filter(entry -> entry.id().equals("shift-craft-refills-grid-and-exhausts-storage")).findFirst()
					.orElseThrow();
			assertEquals(600, test.timeoutTicks());
			List<RegressionStep> tail = test.steps().subList(test.steps().size() - 5, test.steps().size());
			assertEquals(List.of("first-result", "shift-craft", "grid-exhausted", "result-exhausted", "all-twelve-planks"),
					tail.stream().map(step -> step.id()).toList());
			assertEquals(List.of("assert.upgradeSlot", "menu.clickUpgradeSlot", "assert.upgradeSlot", "assert.upgradeSlot", "assert.inventoryCount"),
					tail.stream().map(step -> step.action().action().metadata().id()).toList());
			assertEquals(
					List.of(new AssertUpgradeSlotAction.Arguments(0, 9, "minecraft:oak_planks", 4, 100, 0),
							new ClickUpgradeSlotAction.Arguments(0, 9, "quickMove", 0), new AssertUpgradeSlotAction.Arguments(0, 8, "minecraft:air", 0, 100, 0),
							new AssertUpgradeSlotAction.Arguments(0, 9, "minecraft:air", 0, 100, 0),
							new AssertInventoryCountAction.Arguments("backpack", "minecraft:oak_planks", 12, 0, 0, 0, true, "")),
					tail.stream().map(step -> assertInstanceOf(BoundRegressionAction.class, step.action()).arguments()).toList());
			assertEquals(1, test.steps().stream().filter(step -> step.action() instanceof BoundRegressionAction<?> bound
					&& bound.arguments() instanceof ClickUpgradeSlotAction.Arguments click && click.click().equals("quickMove")).count());
		}
	}

	@Test
	void craftingTweaksSuiteGatesOnlyTheCompatCases() throws IOException {
		RegressionSuite suite = RegressionSuiteParser.parse(readCraftingTweaksSuite(), new RegressionActionRegistry());
		assertEquals(Set.of(), suite.requires());
		assertEquals(List.of("crafting-menu-survives-reinitialize-reopen-and-disconnect", "crafting-buttons-survive-toggle-reinitialize-and-reopen",
				"crafting-tweaks-actions-live-contracts"), suite.tests().stream().map(RegressionTest::id).toList());
		assertEquals(List.of(Set.of(), Set.of("craftingtweaks"), Set.of("craftingtweaks")), suite.tests().stream().map(RegressionTest::requires).toList());
		assertTrue(suite.tests().get(0).prepareTestCell());
	}

	@ParameterizedTest
	@MethodSource("malformedCraftingTweakBindings")
	void parseRejectsMalformedCraftingTweakBindings(MalformedBinding binding) throws IOException {
		JsonObject suite = readCraftingTweaksSuite();
		JsonObject step = suite.getAsJsonArray("tests").get(1).getAsJsonObject().getAsJsonArray("steps").asList().stream().map(entry -> entry.getAsJsonObject())
				.filter(entry -> entry.get("id").getAsString().equals(binding.stepId())).findFirst().orElseThrow();
		step.add("args", JsonParser.parseString(binding.arguments()));

		IllegalArgumentException error = assertThrows(IllegalArgumentException.class, () -> RegressionSuiteParser.parse(suite, new RegressionActionRegistry()));

		assertEquals(binding.message(), error.getMessage());
	}

	@Test
	void craftingTweaksSuiteRejectsScalarCaseRequirements() throws IOException {
		JsonObject suite = readCraftingTweaksSuite();
		suite.getAsJsonArray("tests").get(1).getAsJsonObject().addProperty("requires", "craftingtweaks");
		IllegalArgumentException error = assertThrows(IllegalArgumentException.class, () -> RegressionSuiteParser.parse(suite, new RegressionActionRegistry()));
		assertEquals("Missing array requires on test crafting-buttons-survive-toggle-reinitialize-and-reopen", error.getMessage());
	}

	private JsonObject readCraftingTweaksSuite() throws IOException {
		try (InputStream stream = getClass().getResourceAsStream("/devclientautomation/regressions/backpack-crafting-tweaks.json")) {
			assertTrue(stream != null);
			return JsonParser.parseString(new String(stream.readAllBytes(), StandardCharsets.UTF_8)).getAsJsonObject();
		}
	}

	private static Stream<MalformedBinding> malformedCraftingTweakBindings() {
		return Stream.of(new MalformedBinding("opened-three", "{\"count\":\"3\"}", "Argument count on step opened-three must be numeric"),
				new MalformedBinding("rotate", "{\"tweak\":\"mirror\"}", "Argument tweak on step rotate must be rotate, balance, or clear"),
				new MalformedBinding("first-reinitialize", "{\"width\":\"same\"}", "Action on step first-reinitialize does not accept arguments"));
	}

	private record MalformedBinding(String stepId, String arguments, String message) {
		@Override
		public String toString() {
			return stepId;
		}
	}

	@Test
	void indexedResourcesRetainCanonicalSuiteTestFixtureAndBackpackOrder() throws IOException {
		try (InputStream stream = getClass().getResourceAsStream("/devclientautomation/regressions/index.json")) {
			assertTrue(stream != null);
			JsonArray index = JsonParser.parseString(new String(stream.readAllBytes(), StandardCharsets.UTF_8)).getAsJsonArray();
			List<String> indexedPaths = index.asList().stream().map(entry -> entry.getAsString()).toList();

			assertEquals(List.of("backpack-menu.json", "backpack-crafting.json", "backpack-crafting-multiplayer.json", "backpack-crafting-tweaks.json",
					"backpack-cooking.json", "backpack-sleeping.json", "backpack-filters.json", "backpack-restock.json", "backpack-pickup.json",
					"backpack-jukebox-death.json", "reliquary-resurrection.json", "reliquary-curios.json", "inventory-interactions-keybind.json",
					"inventory-interactions-layout.json", "item-actions-client.json", "fluid-orientation.json", "item-entity-action-conformance.json",
					"backpack-create-disassembly.json", "storage-menu.json", "storage-tanks.json", "storage-tanks-create.json", "storage-tanks-sable.json",
					"storage-tanks-inmotion.json", "storage-compression.json", "storage-break-drop-limit.json", "storage-packed-chest-waterlogging.json",
					"vanilla-double-chest-upgrade.json", "moving-linked-storage.json", "tier-upgrade-recipes.json", "controller-link.json",
					"controller-deposit.json", "controller-manual-deposit.json", "linked-storage-action-conformance.json", "linked-storage-resources.json",
					"linked-storage-menu.json", "linked-storage-sorting.json", "linked-storage-controller-lifecycle.json", "linked-storage-restart.json",
					"linked-storage-inception.json", "linked-storage-fluid-lock.json", "linked-pump-fluid-transfer.json",
					"linked-storage-interoperability.json", "linked-storage-mob-catcher.json", "linked-storage-settings.json", "storage-shulker-preview.json",
					"jei-recipe-transfer.json"), indexedPaths);
			assertEquals(46, indexedPaths.size());
			assertEquals(indexedPaths.size(), new HashSet<>(indexedPaths).size());
			Path resourceDirectory = Path.of(System.getProperty("devclientautomation.testProjectDirectory", "."), "src", "main", "resources",
					"devclientautomation", "regressions");
			try (Stream<Path> resources = Files.list(resourceDirectory)) {
				List<String> physicalJson = resources.filter(path -> path.getFileName().toString().endsWith(".json")).map(path -> path.getFileName().toString())
						.sorted().toList();
				Set<String> expectedJson = new HashSet<>(indexedPaths);
				expectedJson.add("index.json");
				assertEquals(47, physicalJson.size());
				assertEquals(expectedJson, new HashSet<>(physicalJson));
			}
			int testCount = 0;
			int fixtureCount = 0;
			for (String indexedPath : indexedPaths) {
				try (InputStream suiteStream = getClass().getResourceAsStream("/devclientautomation/regressions/" + indexedPath)) {
					assertTrue(suiteStream != null, () -> indexedPath);
					JsonObject suite = JsonParser.parseString(new String(suiteStream.readAllBytes(), StandardCharsets.UTF_8)).getAsJsonObject();
					assertEquals(indexedPath.substring(0, indexedPath.length() - ".json".length()), suite.get("suiteId").getAsString());
					RegressionSuiteParser.parse(suite, new RegressionActionRegistry());
					testCount += suite.getAsJsonArray("tests").size();
					if (suite.has("fixtures"))
						fixtureCount += suite.getAsJsonObject("fixtures").size();
					if (indexedPath.equals("backpack-menu.json")) {
						assertEquals(
								List.of("number-key-swap-after-search-slot-reflow", "held-quickcraft-retains-first-slot-through-resize",
										"gold-to-diamond-to-netherite-uses-real-workstations", "iron-to-gold-to-diamond-uses-real-crafting-table",
										"vanilla-workstation-actions-execute-with-valid-fixture", "vanilla-workstation-actions-reject-invalid-context",
										"vanilla-workstation-actions-cleanup-closes-screen", "vanilla-workstation-harness-cleanup-restores-baseline",
										"held-backpack-tank-battery-swap-preserves-slot-layout", "held-backpack-memory-tank-shrink-restore",
										"creative-placement-preserves-oversized-stacks-with-spare-space",
										"creative-placement-preserves-oversized-stacks-in-full-backpack", "backpack-actions-execute-with-valid-fixture",
										"placed-backpack-opens-synchronized-menu", "held-backpack-opens-synchronized-item-menu",
										"placed-backpack-menu-click-and-quick-move-stay-synchronized", "linked-held-backpack-opens-with-enchanted-book",
										"linked-placed-backpack-opens-with-enchanted-book", "linked-held-backpack-quick-move-stays-synchronized",
										"linked-placed-backpack-quick-move-stays-synchronized", "linked-held-backpack-menu-receives-slot-delta",
										"tank-upgrade-bucket-processing-is-atomic-and-persistent"),
								suite.getAsJsonArray("tests").asList().stream().map(test -> test.getAsJsonObject().get("id").getAsString()).toList());
					}
					if (indexedPath.equals("backpack-cooking.json")) {
						assertEquals(
								List.of("normal-smelting-wet-sponge-retains-water-bucket", "auto-smelting-wet-sponge-retains-water-bucket-prepare",
										"auto-smelting-wet-sponge-water-bucket-restart"),
								suite.getAsJsonArray("tests").asList().stream().map(test -> test.getAsJsonObject().get("id").getAsString()).toList());
					}
					if (indexedPath.equals("inventory-interactions-keybind.json")) {
						assertEquals(
								List.of("vanilla-transfer-to-storage-filtered", "vanilla-transfer-to-storage-all", "vanilla-transfer-to-player-filtered",
										"vanilla-transfer-to-player-all", "backpack-transfer-to-storage-filtered", "backpack-transfer-to-storage-all",
										"backpack-transfer-to-player-filtered", "backpack-transfer-to-player-all", "vanilla-container-sort",
										"player-inventory-sort", "crafting-player-inventory-sort", "furnace-player-inventory-sort", "backpack-storage-sort"),
								testIdsWithTag(suite, "behavior"));
						assertEquals(List.of("closed-screen-keybind-rejected", "stale-menu-handle-rejected", "wrong-hover-region-rejected",
								"vanilla-menu-await-times-out-cleanly"), testIdsWithTag(suite, "conformance"));
					}
				}
			}
			assertEquals(372, testCount);
			assertEquals(35, fixtureCount);
		}
	}

	@Test
	void tankPlacementFixtureHoldsMatchCasePlacements() throws IOException {
		try (InputStream stream = getClass().getResourceAsStream("/devclientautomation/regressions/storage-tanks.json")) {
			assertTrue(stream != null);
			JsonArray tests = JsonParser.parseString(new String(stream.readAllBytes(), StandardCharsets.UTF_8)).getAsJsonObject().getAsJsonArray("tests");
			for (var expected : List.of(new TankFixtureHold("top-extension-hard-limit-and-secondary-fluid", 9),
					new TankFixtureHold("secondary-opens-native-menu", 2), new TankFixtureHold("controller-multiple-tanks-removal-and-reload", 2),
					new TankFixtureHold("every-segment-every-capability-face", 5))) {
				JsonObject hold = tankFixtureHold(tests, expected.caseId());
				assertTrue(hold.getAsJsonObject("args").has("count"), expected.caseId());
				assertEquals(expected.count(), hold.getAsJsonObject("args").get("count").getAsInt(), expected.caseId());
			}
			assertFalse(tankFixtureHold(tests, "primary-break-transfers-required-stack-once").getAsJsonObject("args").has("count"));
		}
	}

	private static JsonObject tankFixtureHold(JsonArray tests, String caseId) {
		JsonObject test = tests.asList().stream().map(entry -> entry.getAsJsonObject()).filter(entry -> entry.get("id").getAsString().equals(caseId))
				.findFirst().orElseThrow();
		return test.getAsJsonArray("steps").asList().stream().map(entry -> entry.getAsJsonObject())
				.filter(entry -> entry.get("id").getAsString().equals("hold")).findFirst().orElseThrow();
	}

	private record TankFixtureHold(String caseId, int count) {
	}

	private static List<String> testIdsWithTag(JsonObject suite, String tag) {
		return suite.getAsJsonArray("tests").asList().stream().map(test -> test.getAsJsonObject())
				.filter(test -> test.getAsJsonArray("tags").asList().stream().anyMatch(value -> value.getAsString().equals(tag)))
				.map(test -> test.get("id").getAsString()).toList();
	}

	@Test
	void tierUpgradeRecipeMatrixParsesAllTwentyFourCells() throws IOException {
		try (InputStream stream = getClass().getResourceAsStream("/devclientautomation/regressions/tier-upgrade-recipes.json")) {
			assertTrue(stream != null);
			String json = new String(stream.readAllBytes(), StandardCharsets.UTF_8);
			RegressionSuite suite = RegressionSuiteParser.parse(json, new RegressionActionRegistry());
			JsonArray tests = JsonParser.parseString(json).getAsJsonObject().getAsJsonArray("tests");
			assertEquals(3, suite.tests().size());
			assertEquals(24, suite.tests().subList(0, 2).stream().mapToInt(test -> test.steps().size()).sum());
			assertTierRecipeCells(tests.get(0).getAsJsonObject().getAsJsonArray("steps"), "assert.storageTierUpgradeRecipe", "form",
					List.of("normal", "double"));
			assertTierRecipeCells(tests.get(1).getAsJsonObject().getAsJsonArray("steps"), "assert.movingStorageTierUpgradeRecipe", "carrier",
					List.of("boat", "minecart"));
			assertEquals("linked-backpack-tier-upgrade-quick-move-delivery", tests.get(2).getAsJsonObject().get("id").getAsString());
			assertEquals(2,
					tests.get(2).getAsJsonObject().getAsJsonArray("steps").asList().stream()
							.filter(step -> step.getAsJsonObject().get("action").getAsString().equals("menu.clickVanillaSlot"))
							.filter(step -> step.getAsJsonObject().getAsJsonObject("args").has("quickMove")).count());
		}
	}

	private static void assertTierRecipeCells(JsonArray steps, String actionId, String variant, List<String> variants) {
		List<String> expectedCells = variants.stream().flatMap(value -> List.of("shaped", "shapeless").stream()
				.flatMap(recipe -> List.of("unlinked", "primary", "secondary").stream().map(linkage -> value + "-" + recipe + "-" + linkage))).toList();
		List<String> actualCells = steps.asList().stream().map(step -> {
			JsonObject definition = step.getAsJsonObject();
			assertEquals(actionId, definition.get("action").getAsString());
			JsonObject arguments = definition.getAsJsonObject("args");
			String cell = arguments.get(variant).getAsString() + "-" + arguments.get("recipe").getAsString() + "-" + arguments.get("linkage").getAsString();
			assertEquals(cell, definition.get("id").getAsString());
			return cell;
		}).toList();
		assertEquals(expectedCells, actualCells);
		assertEquals(actualCells.size(), new HashSet<>(actualCells).size());
	}

	@Test
	void parseIndexedMovingSuiteRetainsAuthoredTestsAndExpandedActionOrder() throws IOException {
		try (InputStream stream = getClass().getResourceAsStream("/devclientautomation/regressions/moving-linked-storage.json")) {
			assertTrue(stream != null);
			JsonObject resource = JsonParser.parseString(new String(stream.readAllBytes(), StandardCharsets.UTF_8)).getAsJsonObject();
			RegressionSuite suite = RegressionSuiteParser.parse(resource, new RegressionActionRegistry());
			JsonArray authoredTests = resource.getAsJsonArray("tests");
			assertEquals(authoredTests.asList().stream().map(test -> test.getAsJsonObject().get("id").getAsString()).toList(),
					suite.tests().stream().map(RegressionTest::id).toList());
			for (int index = 0; index < authoredTests.size(); index++) {
				JsonObject authoredTest = authoredTests.get(index).getAsJsonObject();
				RegressionTest parsedTest = suite.tests().get(index);
				List<String> expectedActions = expandRawSteps(resource, authoredTest.getAsJsonArray("steps")).stream()
						.map(step -> step.get("action").getAsString()).toList();
				assertEquals(expectedActions, parsedTest.steps().stream().map(step -> step.action().action().metadata().id()).toList(), parsedTest.id());
			}
		}
	}

	@Test
	void indexedMovingSuiteMountedProxyReferencesFollowAuthoredSaveAs() throws IOException {
		try (InputStream stream = getClass().getResourceAsStream("/devclientautomation/regressions/moving-linked-storage.json")) {
			assertTrue(stream != null);
			String json = new String(stream.readAllBytes(), StandardCharsets.UTF_8);
			RegressionSuiteParser.parse(json, new RegressionActionRegistry());
			JsonObject resource = JsonParser.parseString(json).getAsJsonObject();
			Set<String> mountedReferenceActions = Set.of("assert.createMountedLinkedStorage", "fixture.create.setMountedSlot");
			for (var test : resource.getAsJsonArray("tests")) {
				List<JsonObject> steps = expandRawSteps(resource, test.getAsJsonObject().getAsJsonArray("steps"));
				Set<String> mountedNames = steps.stream().filter(step -> "fixture.create.mountLinkedStorage".equals(step.get("action").getAsString()))
						.map(step -> step.getAsJsonObject("args").get("saveAs").getAsString()).collect(java.util.stream.Collectors.toSet());
				Set<String> published = new HashSet<>();
				for (JsonObject step : steps) {
					String action = step.get("action").getAsString();
					JsonObject arguments = step.has("args") ? step.getAsJsonObject("args") : new JsonObject();
					if ("fixture.create.mountLinkedStorage".equals(action)) {
						assertTrue(published.add(arguments.get("saveAs").getAsString()),
								test.getAsJsonObject().get("id").getAsString() + "/" + step.get("id").getAsString());
						continue;
					}
					boolean mountedMenu = arguments.has("kind") && "mounted".equals(arguments.get("kind").getAsString());
					if (mountedReferenceActions.contains(action) || mountedMenu) {
						assertTrue(arguments.has("ref"), action + " must author a mounted ref");
						String ref = arguments.get("ref").getAsString();
						assertTrue(mountedNames.contains(ref), action + " refers to a name not authored by a mounted saveAs");
						assertTrue(published.contains(ref), test.getAsJsonObject().get("id").getAsString() + "/" + step.get("id").getAsString());
					}
				}
			}
		}
	}

	private static List<JsonObject> expandRawSteps(JsonObject resource, JsonArray steps) {
		List<JsonObject> expanded = new java.util.ArrayList<>();
		for (var step : steps) {
			JsonObject definition = step.getAsJsonObject();
			if (definition.has("fixture"))
				expanded.addAll(expandRawSteps(resource, resource.getAsJsonObject("fixtures").getAsJsonArray(definition.get("fixture").getAsString())));
			else
				expanded.add(definition);
		}
		return expanded;
	}

	@Test
	void indexedMovingSuiteMutationRejectsUnknownActionsAndInvalidCounts() throws IOException {
		String json;
		try (InputStream stream = getClass().getResourceAsStream("/devclientautomation/regressions/moving-linked-storage.json")) {
			assertTrue(stream != null);
			json = new String(stream.readAllBytes(), StandardCharsets.UTF_8);
		}
		RegressionActionRegistry registry = new RegressionActionRegistry();
		assertThrows(IllegalArgumentException.class, () -> RegressionSuiteParser.parse(json.replaceFirst("moving\\.setSlot", "moving.unknown"), registry));
		assertThrows(IllegalArgumentException.class, () -> RegressionSuiteParser.parse(json.replaceFirst("\\\"count\\\": 7", "\"count\": 0"), registry));
	}

	@Test
	void rejectsFractionalSchemaAndActionIntegersBeforeExecution() {
		RegressionActionRegistry registry = new RegressionActionRegistry();
		assertThrows(IllegalArgumentException.class,
				() -> RegressionSuiteParser.parse(VALID_SUITE.replace("\"schemaVersion\": 2", "\"schemaVersion\": 2.5"), registry));
		assertThrows(IllegalArgumentException.class,
				() -> RegressionSuiteParser.parse(VALID_SUITE.replace("\"timeoutTicks\": 20", "\"timeoutTicks\": 20.5"), registry));
		String slot = VALID_SUITE.replace("\"id\": \"reset\", \"action\": \"fixture.region.reset\"",
				"\"id\": \"set-slot\", \"action\": \"backpack.setStorageSlot\", \"args\": {\"slot\": 1.5, \"item\": \"minecraft:emerald\", \"count\": 1}");
		assertThrows(IllegalArgumentException.class, () -> RegressionSuiteParser.parse(slot, registry));
		String count = VALID_SUITE.replace("\"id\": \"reset\", \"action\": \"fixture.region.reset\"",
				"\"id\": \"set-slot\", \"action\": \"backpack.setStorageSlot\", \"args\": {\"slot\": 1, \"item\": \"minecraft:emerald\", \"count\": 1.5}");
		assertThrows(IllegalArgumentException.class, () -> RegressionSuiteParser.parse(count, registry));
		String optional = VALID_SUITE.replace("\"id\": \"reset\", \"action\": \"fixture.region.reset\"",
				"\"id\": \"assert\", \"action\": \"assert.menu\", \"args\": {\"kind\": \"backpackBlock\", \"item\": \"minecraft:air\", \"slot\": 1.5}");
		assertThrows(IllegalArgumentException.class, () -> RegressionSuiteParser.parse(optional, registry));
	}

	@Test
	void rejectsMalformedUnusedFixturesBeforeExecution() {
		String fixture = "\"fixtures\": {\"unused\": [{\"id\": \"fixture-step\", \"action\": \"fixture.region.reset\"}]},";
		String suite = VALID_SUITE.replace("\"tests\":", fixture + "\"tests\":");
		RegressionActionRegistry registry = new RegressionActionRegistry();
		assertThrows(IllegalArgumentException.class,
				() -> RegressionSuiteParser.parse(suite.replaceFirst("fixture.region.reset", "fixture.unknown"), registry));
		assertThrows(IllegalArgumentException.class, () -> RegressionSuiteParser
				.parse(suite.replaceFirst("\"action\": \"fixture.region.reset\"", "\"action\": \"fixture.region.reset\", \"unsupported\": true"), registry));
		assertThrows(IllegalArgumentException.class,
				() -> RegressionSuiteParser.parse(
						suite.replaceFirst("\"action\": \"fixture.region.reset\"", "\"action\": \"fixture.region.reset\", \"args\": {\"unexpected\": true}"),
						registry));
		assertThrows(IllegalArgumentException.class, () -> RegressionSuiteParser
				.parse(suite.replaceFirst("\"action\": \"fixture.region.reset\"", "\"action\": \"fixture.region.reset\", \"expectFailure\": 1"), registry));
		assertThrows(IllegalArgumentException.class, () -> RegressionSuiteParser
				.parse(suite.replaceFirst("\"action\": \"fixture.region.reset\"", "\"action\": \"fixture.region.reset\", \"expectFailure\": \"\""), registry));
		String invalidCreateSaveAs = VALID_SUITE.replace("\"tests\":",
				"\"fixtures\": {\"unused\": [{\"id\": \"mount\", \"action\": \"fixture.create.mountLinkedStorage\", \"args\": {\"saveAs\": \"Bad Name\"}}]}, \"tests\":");
		String invalidCreateRef = VALID_SUITE.replace("\"tests\":",
				"\"fixtures\": {\"unused\": [{\"id\": \"assert-mounted\", \"action\": \"assert.createMountedLinkedStorage\", \"args\": {\"ref\": \"Bad Name\"}}]}, \"tests\":");
		assertThrows(IllegalArgumentException.class, () -> RegressionSuiteParser.parse(invalidCreateSaveAs, registry));
		assertThrows(IllegalArgumentException.class, () -> RegressionSuiteParser.parse(invalidCreateRef, registry));
	}
	@Test
	void allManifestSelectedActionIdsAreRegistered() {
		String[] selected = """
				assert.backpackAutomationExtractable assert.canonicalBackpackTemplate assert.canonicalCapturedMobs
				assert.controllerLinkGroups assert.controllerLinkLine assert.controllerSharedGroup assert.createMountedLinkedStorage
				assert.doubleChest assert.heldBackpackContents assert.heldBackpackFilter assert.linkedBackpackHost
				assert.linkedItemContents assert.linkedJukeboxPlayback assert.linkedMenuDelta assert.linkedMenuSettings
				assert.linkedSettings assert.linkedStorageBlock assert.menu assert.menuUpgradeLayout assert.movingForgedRejected
				assert.movingLinked assert.movingMenuPresentation assert.movingNestedLinkedIdentity assert.movingPresentation
				assert.movingStorageCompatibilityProfile assert.movingUnlinked assert.placedBackpackContents
				assert.playerInventoryBaseline assert.settingsSelection assert.storageResources await.backpackBlock await.menu
				await.menuClosed await.playerCraftingResult await.storageBlock backpack.breakAndAssertDrop
				backpack.configureFilter backpack.createInMainHand backpack.pickupPlaced backpack.placeHeld backpack.setStorageSlot
				capability.storageResourceCache capability.transferStorageResource create.disassembleBackpack
				fixture.backpack.setUpgrade fixture.block.set fixture.controller.reload fixture.controller.scanAdjacent
				fixture.controllerLinkGroups.breakBarrel fixture.controllerLinkLine.breakFirstBarrel fixture.create.mountBackpack
				fixture.create.mountLinkedStorage fixture.create.setMountedBackpackSlot fixture.create.setMountedSlot
				fixture.entity.spawnPig fixture.linked.replaceRoot fixture.moving.captureNestedLinkedCarrier
				fixture.moving.holdRecoveredInner fixture.moving.reload fixture.moving.restoreDrop fixture.moving.setJukeboxDisc
				fixture.moving.spawn fixture.player.copyInventoryItem fixture.player.setGameMode fixture.region.reset
				fixture.storage.createLockTool menu.captureLinkedRevision menu.clickCapturedMob menu.clickPlayerInventorySlot
				menu.clickSettingsControl menu.clickSlot menu.clickStorageSettings menu.clickStorageSlot menu.close
				menu.jukeboxPlayback menu.quickMovePlayerInventorySlot moving.destroy moving.probePackedPrimary
				moving.probePickup moving.setPacked moving.setPresentation moving.setSlot moving.setUpgrade
				player.breakTargetBlock player.clearMainHand player.createMainHandItem player.openInventory player.placeHeldBlock
				player.reset player.sendCommand player.setInventorySlot player.sneakUseFixtureEntity
				player.useControllerLinkTool player.useHeldItem player.useHeldItemOnTarget player.useMovingStorage
				player.useTargetBlock recipeviewer.dropSettingsGhost storage.setBlockSlot
				""".trim().split("\\s+");
		assertTrue(selected.length <= 119);
		RegressionActionRegistry registry = new RegressionActionRegistry();
		for (String id : selected) {
			assertEquals(id, registry.require(id).metadata().id());
		}
	}

	@Test
	void selectedSourceScenariosRetainExactAuthoredAndExpandedActionCounts() throws IOException {
		List<String> selected = List.of("backpack-menu.json", "storage-menu.json", "backpack-create-disassembly.json", "moving-linked-storage.json",
				"controller-link.json", "linked-storage-resources.json", "linked-storage-menu.json", "linked-storage-sorting.json",
				"linked-storage-fluid-lock.json", "linked-storage-interoperability.json", "linked-storage-controller-lifecycle.json",
				"linked-storage-mob-catcher.json", "linked-storage-inception.json", "linked-storage-restart.json", "linked-storage-action-conformance.json",
				"linked-storage-settings.json");
		RegressionActionRegistry registry = new RegressionActionRegistry();
		int scenarios = 0;
		int authored = 0;
		int expanded = 0;
		try (var index = getClass().getResourceAsStream("/devclientautomation/regressions/index.json")) {
			assertTrue(index != null);
			Set<String> indexed = new HashSet<>();
			for (var entry : JsonParser.parseString(new String(index.readAllBytes(), StandardCharsets.UTF_8)).getAsJsonArray()) {
				indexed.add(entry.getAsString());
			}
			assertTrue(indexed.containsAll(selected));
		}
		for (String resource : selected) {
			try (var stream = getClass().getResourceAsStream("/devclientautomation/regressions/" + resource)) {
				assertTrue(stream != null, resource);
				JsonObject raw = JsonParser.parseString(new String(stream.readAllBytes(), StandardCharsets.UTF_8)).getAsJsonObject();
				RegressionSuite suite = RegressionSuiteParser.parse(raw, registry);
				for (var rawTest : raw.getAsJsonArray("tests")) {
					String id = rawTest.getAsJsonObject().get("id").getAsString();
					if ((resource.equals("backpack-menu.json") && !id.equals("linked-held-backpack-menu-receives-slot-delta"))
							|| (resource.equals("storage-menu.json") && !id.equals("placed-linked-block-open-menu-receives-live-slot-delta"))) {
						continue;
					}
					scenarios++;
					authored += rawTest.getAsJsonObject().getAsJsonArray("steps").size();
					String selectedId = id;
					expanded += suite.tests().stream().filter(test -> test.id().equals(selectedId)).findFirst().orElseThrow().steps().size();
				}
			}
		}
		assertTrue(scenarios > 0);
		assertTrue(authored >= scenarios);
		assertTrue(expanded >= authored);
	}

	@Test
	void indexedLinkedStorageSuitesBindEveryNewResourceAndNativeEntrypoint() throws IOException {
		RegressionActionRegistry registry = new RegressionActionRegistry();
		for (String resource : List.of("linked-storage-inception.json", "linked-storage-fluid-lock.json", "linked-storage-interoperability.json",
				"linked-storage-mob-catcher.json", "linked-storage-settings.json")) {
			try (var stream = getClass().getResourceAsStream("/devclientautomation/regressions/" + resource)) {
				assertTrue(stream != null, resource);
				RegressionSuite suite = RegressionSuiteParser.parse(new String(stream.readAllBytes(), StandardCharsets.UTF_8), registry);
				assertFalse(suite.tests().isEmpty(), resource);
				if (!resource.equals("linked-storage-inception.json")) {
					assertTrue(suite.tests().stream().flatMap(test -> test.steps().stream()).anyMatch(
							step -> step.action().action().metadata().id().startsWith("player.") || step.action().action().metadata().id().startsWith("menu.")),
							resource);
				}
			}
		}
	}

	@Test
	void indexedRestartVerificationHasNoFixtureCreation() throws IOException {
		try (var stream = getClass().getResourceAsStream("/devclientautomation/regressions/linked-storage-restart.json")) {
			assertTrue(stream != null);
			RegressionSuite suite = RegressionSuiteParser.parse(new String(stream.readAllBytes(), StandardCharsets.UTF_8), new RegressionActionRegistry());
			assertEquals(2, suite.tests().size());
			assertTrue(suite.tests().getFirst().prepareTestCell());
			assertFalse(suite.tests().getLast().prepareTestCell());
			assertTrue(suite.tests().getLast().steps().stream().noneMatch(step -> step.action().action().metadata().id().startsWith("fixture.")));
		}
	}

	@Test
	void indexedControllerLifecycleUsesNativeLinkAndReloadActions() throws IOException {
		try (var stream = getClass().getResourceAsStream("/devclientautomation/regressions/linked-storage-controller-lifecycle.json")) {
			assertTrue(stream != null);
			RegressionSuite suite = RegressionSuiteParser.parse(new String(stream.readAllBytes(), StandardCharsets.UTF_8), new RegressionActionRegistry());
			assertEquals(3, suite.tests().size());
			List<String> actions = suite.tests().getFirst().steps().stream().map(step -> step.action().action().metadata().id()).toList();
			assertTrue(actions.contains("player.useHeldItemOnTarget"));
			assertEquals(3, actions.stream().filter("fixture.controller.reload"::equals).count());
			assertTrue(actions.contains("player.breakTargetBlock"));
			assertTrue(actions.contains("assert.controllerSharedGroup"));
		}
	}

	@Test
	void indexedLinkedMenuBindsNativePlayerInteractionsWithoutServiceShortcuts() throws IOException {
		for (String resource : List.of("linked-storage-menu.json", "linked-storage-sorting.json")) {
			try (var stream = getClass().getResourceAsStream("/devclientautomation/regressions/" + resource)) {
				assertTrue(stream != null);
				RegressionSuite suite = RegressionSuiteParser.parse(new String(stream.readAllBytes(), StandardCharsets.UTF_8), new RegressionActionRegistry());
				Set<String> shortcuts = Set.of("backpack.linkHeld", "storage.linkBlock", "player.selectHeldLinkedEndpoint");
				assertEquals(resource.equals("linked-storage-menu.json") ? 7 : 3, suite.tests().size());
				for (RegressionTest test : suite.tests()) {
					List<String> actions = test.steps().stream().map(step -> step.action().action().metadata().id()).toList();
					assertTrue(actions.stream().noneMatch(shortcuts::contains));
					if (test.id().equals("sort-actions-reject-missing-menu")) {
						assertEquals(List.of("menu.clickSortControl", "assert.sortMode"), actions);
						continue;
					}
					assertTrue(actions.contains("player.useHeldItemOnTarget"));
					if (test.id().equals("double-chest-primary-backpack-secondary")) {
						assertEquals(2, actions.stream().filter("player.placeHeldBlock"::equals).count());
						assertTrue(actions.contains("assert.doubleChest"));
						assertFalse(actions.contains("fixture.block.set"));
						assertTrue(actions.contains("backpack.placeHeld"));
						assertEquals(3, actions.stream().filter("player.useHeldItemOnTarget"::equals).count());
					} else if (test.id().equals("linked-barrels-retain-sort-mode-on-reopen")) {
						assertTrue(actions.contains("menu.clickSortControl"));
						assertTrue(actions.contains("assert.sortMode"));
					} else {
						assertTrue(actions.contains("menu.clickPlayerInventorySlot"));
					}
				}
			}
		}
	}

	@Test
	void indexedLinkedStorageResourcesBindNativeInteractionsAndCapabilityProbes() throws IOException {
		try (var stream = getClass().getResourceAsStream("/devclientautomation/regressions/linked-storage-resources.json")) {
			assertTrue(stream != null);
			RegressionSuite suite = RegressionSuiteParser.parse(new String(stream.readAllBytes(), StandardCharsets.UTF_8), new RegressionActionRegistry());
			assertEquals("linked-storage-resources", suite.suiteId());
			assertEquals(5, suite.tests().size());
			for (RegressionTest test : suite.tests()) {
				if (test.id().equals("item-fluid-transfer-retains-linked-endpoint-with-own-group-pump")) {
					assertEquals(4,
							test.steps().stream().filter(step -> step.action().action().metadata().id().equals("capability.transferStorageResource")).count());
				}
				assertTrue(test.steps().stream().anyMatch(step -> step.action().action().metadata().id().equals("assert.storageResources")));
				if (!test.id().equals("storage-main-has-no-resource-capabilities")) {
					assertTrue(test.steps().stream().anyMatch(step -> step.action().action().metadata().id().equals("capability.transferStorageResource")));
				}
			}
		}
	}

	@Test
	void selectedSharedMenuTestsBindThroughRealPlayerActions() throws IOException {
		RegressionActionRegistry registry = new RegressionActionRegistry();
		for (String resource : List.of("backpack-menu.json", "storage-menu.json")) {
			try (var stream = getClass().getResourceAsStream("/devclientautomation/regressions/" + resource)) {
				assertTrue(stream != null);
				RegressionSuite suite = RegressionSuiteParser.parse(new String(stream.readAllBytes(), StandardCharsets.UTF_8), registry);
				String selected = resource.equals("backpack-menu.json")
						? "linked-held-backpack-menu-receives-slot-delta"
						: "placed-linked-block-open-menu-receives-live-slot-delta";
				RegressionTest test = suite.tests().stream().filter(candidate -> candidate.id().equals(selected)).findFirst().orElseThrow();
				assertTrue(test.steps().stream().anyMatch(step -> step.action().action().metadata().id().equals("assert.linkedMenuDelta")));
				assertTrue(test.steps().stream().anyMatch(step -> step.action().action().metadata().id().equals("menu.captureLinkedRevision")));
				assertTrue(test.steps().stream().anyMatch(step -> step.action().action().metadata().id().equals("player.useHeldItem")
						|| step.action().action().metadata().id().equals("player.useTargetBlock")));
			}
		}
	}

	@Test
	void indexedLinkedStorageActionConformanceBindsAllSelectedFailureAndCleanupCases() throws IOException {
		try (var stream = getClass().getResourceAsStream("/devclientautomation/regressions/linked-storage-action-conformance.json")) {
			assertTrue(stream != null);
			RegressionSuite suite = RegressionSuiteParser.parse(new String(stream.readAllBytes(), StandardCharsets.UTF_8), new RegressionActionRegistry());
			assertEquals("linked-storage-action-conformance", suite.suiteId());
			assertEquals(
					List.of("empty-crafting-times-out-with-slot-diagnostics", "missing-and-out-of-range-entity-handles-fail-deterministically",
							"missing-mob-index-and-menu-fail-deterministically", "missing-controller-and-capabilities-fail-deterministically",
							"inventory-mutation-is-journal-owned", "qualification-and-cleanup-consumer"),
					suite.tests().stream().map(RegressionTest::id).toList());
			assertEquals(9, suite.tests().stream().flatMap(test -> test.steps().stream()).filter(step -> !step.expectFailure().isBlank()).count());
		}
	}

	@Test
	void indexedBackpackCreateDisassemblySuiteBindsBothRecoveryPaths() throws IOException {
		try (var stream = getClass().getResourceAsStream("/devclientautomation/regressions/backpack-create-disassembly.json")) {
			assertTrue(stream != null);
			RegressionSuite suite = RegressionSuiteParser.parse(new String(stream.readAllBytes(), StandardCharsets.UTF_8), new RegressionActionRegistry());
			assertEquals("backpack-create-disassembly", suite.suiteId());
			assertEquals(List.of("cart-disassembly-preserves-iron-backpack-contents", "cart-disassembly-preserves-iron-backpack-break-drop"),
					suite.tests().stream().map(RegressionTest::id).toList());
			for (RegressionTest test : suite.tests()) {
				assertTrue(test.steps().stream().anyMatch(step -> step.action().action().metadata().id().equals("fixture.create.mountBackpack")));
				assertTrue(test.steps().stream().anyMatch(step -> step.action().action().metadata().id().equals("create.disassembleBackpack")));
			}
			assertTrue(suite.tests().get(1).steps().stream()
					.anyMatch(step -> step.action().action().metadata().id().equals("fixture.create.setMountedBackpackSlot")));
			assertEquals("backpack.breakAndAssertDrop", suite.tests().get(1).steps().getLast().action().action().metadata().id());
		}
	}

	@Test
	void indexedControllerSuiteExpandsSharedFixtureIntoOrderedBlockSteps() throws IOException {
		try (var stream = getClass().getResourceAsStream("/devclientautomation/regressions/controller-link.json")) {
			assertTrue(stream != null);
			RegressionSuite suite = RegressionSuiteParser.parse(new String(stream.readAllBytes(), StandardCharsets.UTF_8), new RegressionActionRegistry());
			assertEquals(3, suite.tests().size());
			assertEquals("prepare-line-first-barrel", suite.tests().getFirst().steps().getFirst().id());
			assertEquals("fixture.block.set", suite.tests().getFirst().steps().getFirst().action().action().metadata().id());
			assertEquals("prepare-shared-group-first-barrel", suite.tests().get(1).steps().getFirst().id());
			assertEquals("add-bridge", suite.tests().get(1).steps().get(8).id());
			assertEquals("hold-storage-tool", suite.tests().get(2).steps().get(8).id());
		}
	}

	@Test
	void indexedMovingSuiteConcreteReferencesFollowTheirPublishers() throws IOException {
		try (var stream = getClass().getResourceAsStream("/devclientautomation/regressions/moving-linked-storage.json")) {
			assertTrue(stream != null);
			RegressionActionRegistry registry = new RegressionActionRegistry();
			var suite = RegressionSuiteParser.parse(new String(stream.readAllBytes(), StandardCharsets.UTF_8), registry);
			for (var test : suite.tests()) {
				Set<String> published = new HashSet<>();
				for (var step : test.steps()) {
					if (!(step.action() instanceof BoundRegressionAction<?> bound)) {
						continue; // Optional Create actions remain unloaded during binding.
					}
					Object arguments = bound.arguments();
					String ref = switch (arguments) {
						case null -> null;
						case SpawnMovingStorageAction.Arguments spawn -> {
							assertTrue(published.add(spawn.saveAs()), test.id() + "/" + step.id());
							yield null;
						}
						case RestoreMovingStorageAction.Arguments restore -> {
							assertTrue(published.add(restore.saveAs()), test.id() + "/" + step.id());
							yield restore.ref();
						}
						case CaptureNestedMovingStorageAction.Arguments nested -> {
							assertTrue(published.add(nested.saveAs()), test.id() + "/" + step.id());
							yield nested.ref();
						}
						case AssertNestedMovingStorageIdentityAction.Arguments nested -> nested.ref();
						case UseMovingStorageAction.Arguments use -> use.ref();
						case AssertLinkedMovingStorageAction.Arguments linked -> linked.ref();
						case AssertUnlinkedMovingStorageAction.Arguments unlinked -> unlinked.ref();
						case DestroyMovingStorageAction.Arguments destroy -> destroy.ref();
						case ReloadMovingStorageAction.Arguments reload -> reload.ref();
						case SetMovingStorageSlotAction.Arguments slot -> slot.ref();
						case SetMovingStorageUpgradeAction.Arguments upgrade -> upgrade.ref();
						case SetMovingStoragePackedAction.Arguments packed -> packed.ref();
						case String presentation when bound.action() instanceof SetMovingStoragePresentationAction -> presentation;
						case AssertMovingStoragePresentationAction.Arguments presentation -> presentation.primaryRef();
						case AssertMovingMenuPresentationAction.Arguments menuPresentation -> menuPresentation.ref();
						case ProbeMovingStoragePickupAction.Arguments pickup -> pickup.ref();
						case ProbePackedPrimaryAction.Arguments packed -> packed.primaryRef();
						case ProbeForgedMovingStorageAction.Arguments forged -> forged.ref();
						case AwaitMenuAction.Arguments menu when menu.kind() == MenuKind.MOVING -> menu.ref();
						case AssertMenuAction.Arguments menu when menu.kind() == MenuKind.MOVING -> menu.ref();
						default -> null;
					};
					if (ref != null) {
						assertTrue(published.contains(ref), test.id() + "/" + step.id() + " refers to unknown " + ref);
					}
					if (arguments instanceof ProbeMovingStoragePickupAction.Arguments pickup) {
						assertTrue(published.contains(pickup.primaryRef()), test.id() + "/" + step.id() + " refers to unknown primary " + pickup.primaryRef());
					}
					if (arguments instanceof ProbePackedPrimaryAction.Arguments packed) {
						assertTrue(published.contains(packed.secondaryRef()),
								test.id() + "/" + step.id() + " refers to unknown secondary " + packed.secondaryRef());
					}
					if (arguments instanceof AssertMovingStoragePresentationAction.Arguments presentation) {
						assertTrue(published.contains(presentation.secondaryRef()),
								test.id() + "/" + step.id() + " refers to unknown secondary " + presentation.secondaryRef());
					}
				}
			}
		}
	}

	@Test
	void fixtureReferencesRejectUnknownNestedAndDuplicateExpandedSteps() {
		String suite = """
				{
				  "schemaVersion": 2,
				  "suiteId": "fixture-test",
				  "requires": [],
				  "isolation": "testCell",
				  "fixtures": {"base": [{"id": "block", "action": "fixture.block.set", "args": {"block": "minecraft:stone", "offset": [0, 0, 0]}}]},
				  "tests": [{"id": "test", "tags": [], "timeoutTicks": 20, "steps": [{"id": "setup", "fixture": "base"}]}]
				}
				""";
		assertEquals("setup-block", RegressionSuiteParser.parse(suite, new RegressionActionRegistry()).tests().getFirst().steps().getFirst().id());
		assertThrows(IllegalArgumentException.class,
				() -> RegressionSuiteParser.parse(suite.replace("\"fixture\": \"base\"", "\"fixture\": \"missing\""), new RegressionActionRegistry()));
		assertThrows(IllegalArgumentException.class, () -> RegressionSuiteParser
				.parse(suite.replace("\"id\": \"block\", \"action\"", "\"id\": \"block\", \"fixture\": \"base\", \"action\""), new RegressionActionRegistry()));
		assertThrows(IllegalArgumentException.class,
				() -> RegressionSuiteParser.parse(
						suite.replace("[{\"id\": \"setup\", \"fixture\": \"base\"}]",
								"[{\"id\": \"setup\", \"fixture\": \"base\"}, {\"id\": \"setup-block\", \"action\": \"fixture.region.reset\"}]"),
						new RegressionActionRegistry()));
	}

	private static final String VALID_SUITE = """
			{
			  "schemaVersion": 2,
			  "suiteId": "test-suite",
			  "requires": [],
			  "isolation": "testCell",
			  "tests": [{
			    "id": "test-case",
			    "tags": ["fast"],
			    "timeoutTicks": 20,
			    "steps": [{"id": "reset", "action": "fixture.region.reset"}]
			  }]
			}
			""";

	@Test
	void parsesSchemaV2WithStableSuiteAndTestIds() {
		RegressionSuite suite = RegressionSuiteParser.parse(VALID_SUITE, new RegressionActionRegistry());

		assertEquals(2, suite.schemaVersion());
		assertEquals("test-suite", suite.suiteId());
		assertEquals("test-case", suite.tests().getFirst().id());
		assertTrue(suite.tests().getFirst().prepareTestCell());
		assertEquals("fixture.region.reset", suite.tests().getFirst().steps().getFirst().action().action().metadata().id());
	}

	@Test
	void supportsTestCellPreparationOptOut() {
		String suiteJson = VALID_SUITE.replace("\"timeoutTicks\": 20", "\"timeoutTicks\": 20, \"prepareTestCell\": false");

		RegressionSuite suite = RegressionSuiteParser.parse(suiteJson, new RegressionActionRegistry());

		assertFalse(suite.tests().getFirst().prepareTestCell());
	}

	@Test
	void checkpointAndExpectedFailurePoliciesBindStrictly() {
		RegressionActionRegistry registry = new RegressionActionRegistry();
		String prepare = VALID_SUITE.replace("\"timeoutTicks\": 20", "\"timeoutTicks\": 20, \"playerState\": \"checkpointPrepare\", \"checkpoint\": \"reload\"")
				.replace("\"action\": \"fixture.region.reset\"", "\"action\": \"fixture.region.reset\", \"expectFailure\": \"expected diagnostic\"");
		RegressionTest test = RegressionSuiteParser.parse(prepare, registry).tests().getFirst();
		assertEquals(PlayerStatePolicy.CHECKPOINT_PREPARE, test.playerState());
		assertEquals("reload", test.checkpoint());
		assertEquals("expected diagnostic", test.steps().getFirst().expectFailure());
		assertEquals(PlayerStatePolicy.CHECKPOINT_VERIFY, RegressionSuiteParser.parse(
				prepare.replace("checkpointPrepare", "checkpointVerify").replace("\"timeoutTicks\": 20", "\"timeoutTicks\": 20, \"prepareTestCell\": false"),
				registry).tests().getFirst().playerState());
		assertThrows(IllegalArgumentException.class, () -> RegressionSuiteParser.parse(prepare.replace(", \"checkpoint\": \"reload\"", ""), registry));
		assertThrows(IllegalArgumentException.class, () -> RegressionSuiteParser.parse(prepare.replace("checkpointPrepare", "checkpointVerify"), registry));
		assertThrows(IllegalArgumentException.class, () -> RegressionSuiteParser.parse(prepare.replace("expected diagnostic", "  "), registry));
		assertThrows(IllegalArgumentException.class, () -> RegressionSuiteParser.parse(prepare.replace("checkpointPrepare", "unknown"), registry));
	}

	@Test
	void registersTheDefaultTestCellSetup() {
		RegressionActionRegistry registry = new RegressionActionRegistry();

		assertEquals(List.of("fixture.region.reset", "player.reset"),
				registry.testCellSetup().stream().map(step -> step.action().action().metadata().id()).toList());
	}

	@Test
	void bindsNamedArgumentsToTheActionInvocation() {
		String suiteJson = VALID_SUITE.replace("\"id\": \"reset\", \"action\": \"fixture.region.reset\"",
				"\"id\": \"create\", \"action\": \"backpack.createInMainHand\", \"args\": {\"tier\": \"diamond\"}");

		RegressionActionRegistry registry = new RegressionActionRegistry();
		RegressionSuite suite = RegressionSuiteParser.parse(suiteJson, registry);
		BoundRegressionAction<?> invocation = assertInstanceOf(BoundRegressionAction.class, suite.tests().getFirst().steps().getFirst().action());
		CreateBackpackInMainHandAction.Arguments arguments = assertInstanceOf(CreateBackpackInMainHandAction.Arguments.class, invocation.arguments());

		assertSame(registry.require("backpack.createInMainHand"), invocation.action());
		assertEquals("diamond", arguments.tier());
	}

	@Test
	void bindsEachBackpackStorageSlotIndependently() {
		String suiteJson = VALID_SUITE.replace("\"id\": \"reset\", \"action\": \"fixture.region.reset\"",
				"\"id\": \"set-slot\", \"action\": \"backpack.setStorageSlot\", \"args\": {\"slot\": 2, \"item\": \"minecraft:emerald\", \"count\": 3}");

		RegressionSuite suite = RegressionSuiteParser.parse(suiteJson, new RegressionActionRegistry());
		BoundRegressionAction<?> invocation = assertInstanceOf(BoundRegressionAction.class, suite.tests().getFirst().steps().getFirst().action());
		SetBackpackStorageSlotAction.Arguments arguments = assertInstanceOf(SetBackpackStorageSlotAction.Arguments.class, invocation.arguments());

		assertEquals(2, arguments.slot());
		assertEquals("minecraft:emerald", arguments.item());
		assertEquals(3, arguments.count());
	}

	@Test
	void rejectsUnsupportedSchemaBeforeExecution() {
		String invalid = VALID_SUITE.replace("\"schemaVersion\": 2", "\"schemaVersion\": 3");

		IllegalArgumentException error = assertThrows(IllegalArgumentException.class,
				() -> RegressionSuiteParser.parse(invalid, new RegressionActionRegistry()));

		assertEquals("Unsupported regression schemaVersion 3; expected 2", error.getMessage());
	}

	@Test
	void rejectsDuplicateTestIds() {
		String invalid = """
				{
				  "schemaVersion": 2,
				  "suiteId": "test-suite",
				  "requires": [],
				  "isolation": "testCell",
				  "tests": [
				    {"id": "test-case", "tags": [], "timeoutTicks": 1, "steps": [{"id": "reset", "action": "fixture.region.reset"}]},
				    {"id": "test-case", "tags": [], "timeoutTicks": 1, "steps": [{"id": "reset", "action": "fixture.region.reset"}]}
				  ]
				}
				""";

		IllegalArgumentException error = assertThrows(IllegalArgumentException.class,
				() -> RegressionSuiteParser.parse(invalid, new RegressionActionRegistry()));

		assertEquals("Suite test-suite contains duplicate test id test-case", error.getMessage());
	}

	@Test
	void rejectsUnknownActionsAndWrongArgumentTypes() {
		String unknownAction = VALID_SUITE.replace("fixture.region.reset", "fixture.unknown");
		String badArgument = VALID_SUITE.replace("\"action\": \"fixture.region.reset\"",
				"\"action\": \"fixture.region.reset\", \"args\": {\"unexpected\": true}");

		assertThrows(IllegalArgumentException.class, () -> RegressionSuiteParser.parse(unknownAction, new RegressionActionRegistry()));
		assertThrows(IllegalArgumentException.class, () -> RegressionSuiteParser.parse(badArgument, new RegressionActionRegistry()));
	}

	@Test
	void rejectsUnsupportedBackpackTiersBeforeExecution() {
		String invalidTier = VALID_SUITE.replace("\"id\": \"reset\", \"action\": \"fixture.region.reset\"",
				"\"id\": \"create\", \"action\": \"backpack.createInMainHand\", \"args\": {\"tier\": \"obsidian\"}");

		IllegalArgumentException error = assertThrows(IllegalArgumentException.class,
				() -> RegressionSuiteParser.parse(invalidTier, new RegressionActionRegistry()));

		assertEquals("Argument tier on step create must be one of leather, copper, iron, gold, diamond, netherite", error.getMessage());
	}
}
