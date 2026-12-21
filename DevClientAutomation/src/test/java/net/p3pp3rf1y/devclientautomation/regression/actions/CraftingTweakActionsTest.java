package net.p3pp3rf1y.devclientautomation.regression.actions;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.Locale;
import java.util.Set;

import static net.p3pp3rf1y.devclientautomation.regression.actions.RegressionActionTestSupport.arguments;
import static net.p3pp3rf1y.devclientautomation.regression.actions.RegressionActionTestSupport.assertMetadata;
import static net.p3pp3rf1y.devclientautomation.regression.actions.RegressionActionTestSupport.bind;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class CraftingTweakActionsTest {
	private static final Set<String> COMPAT_DEPENDENCIES = Set.of("minecraft:client", "sophisticatedcore", "craftingtweaks");

	@Test
	void metadataDescribesButtonCountDependencies() {
		var action = new AssertCraftingTweakButtonsAction();

		assertMetadata(action, "assert.craftingTweakButtons", COMPAT_DEPENDENCIES);
	}

	@ParameterizedTest
	@ValueSource(ints = {0, 3})
	void bindAcceptsNonnegativeButtonCounts(int count) {
		var action = new AssertCraftingTweakButtonsAction();

		int bound = arguments(bind(action, "{\"count\":" + count + "}"), Integer.class);

		assertEquals(count, bound);
	}

	@ParameterizedTest
	@ValueSource(strings = {"{}", "{\"count\":-1}", "{\"count\":1.5}", "{\"count\":\"3\"}", "{\"count\":3,\"extra\":true}"})
	void bindRejectsInvalidButtonCounts(String json) {
		var action = new AssertCraftingTweakButtonsAction();

		assertThrows(IllegalArgumentException.class, () -> bind(action, json));
	}

	@Test
	void metadataDescribesClickDependencies() {
		var action = new ClickCraftingTweakButtonAction();

		assertMetadata(action, "menu.clickCraftingTweakButton", COMPAT_DEPENDENCIES);
	}

	@ParameterizedTest
	@EnumSource(ClickCraftingTweakButtonAction.Tweak.class)
	void bindAcceptsNamedTweaks(ClickCraftingTweakButtonAction.Tweak tweak) {
		var action = new ClickCraftingTweakButtonAction();
		String json = "{\"tweak\":\"" + tweak.name().toLowerCase(Locale.ROOT) + "\"}";

		ClickCraftingTweakButtonAction.Tweak bound = arguments(bind(action, json), ClickCraftingTweakButtonAction.Tweak.class);

		assertEquals(tweak, bound);
	}

	@ParameterizedTest
	@ValueSource(strings = {"{}", "{\"tweak\":0}", "{\"tweak\":\"transfer\"}", "{\"tweak\":\"rotate\",\"extra\":true}"})
	void bindRejectsUnknownOrMalformedTweaks(String json) {
		var action = new ClickCraftingTweakButtonAction();

		assertThrows(IllegalArgumentException.class, () -> bind(action, json));
	}

	@Test
	void metadataDescribesReinitializationDependencies() {
		var action = new ReinitializeScreenAction();

		assertMetadata(action, "screen.reinitialize", Set.of("minecraft:client"));
	}

	@Test
	void bindAcceptsEmptyReinitializationArguments() {
		var action = new ReinitializeScreenAction();

		ReinitializeScreenAction.Arguments bound = arguments(bind(action, "{}"), ReinitializeScreenAction.Arguments.class);

		assertEquals(new ReinitializeScreenAction.Arguments(), bound);
	}

	@Test
	void bindRejectsUnexpectedReinitializationArguments() {
		var action = new ReinitializeScreenAction();

		assertThrows(IllegalArgumentException.class, () -> bind(action, "{\"width\":320}"));
	}
}
