package net.p3pp3rf1y.devclientautomation.regression.actions;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;

import static net.p3pp3rf1y.devclientautomation.regression.actions.RegressionActionTestSupport.arguments;
import static net.p3pp3rf1y.devclientautomation.regression.actions.RegressionActionTestSupport.assertMetadata;
import static net.p3pp3rf1y.devclientautomation.regression.actions.RegressionActionTestSupport.bind;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class CraftingTweakActionsTest {
	private static final Set<String> COMPAT_DEPENDENCIES = Set.of("minecraft:client", "sophisticatedcore", "craftingtweaks");

	@Test
	void buttonCountBindsOnlyNonnegativeIntegers() {
		var action = new AssertCraftingTweakButtonsAction();
		assertMetadata(action, "assert.craftingTweakButtons", COMPAT_DEPENDENCIES);
		assertEquals(0, arguments(bind(action, "{\"count\":0}"), Integer.class));
		assertEquals(3, arguments(bind(action, "{\"count\":3}"), Integer.class));
		for (String invalid : List.of("{}", "{\"count\":-1}", "{\"count\":1.5}", "{\"count\":\"3\"}", "{\"count\":3,\"extra\":true}")) {
			assertThrows(IllegalArgumentException.class, () -> bind(action, invalid), invalid);
		}
	}

	@Test
	void clickBindsOnlyTheThreeNamedTweaks() {
		var action = new ClickCraftingTweakButtonAction();
		assertMetadata(action, "menu.clickCraftingTweakButton", COMPAT_DEPENDENCIES);
		assertEquals(ClickCraftingTweakButtonAction.Tweak.ROTATE,
				arguments(bind(action, "{\"tweak\":\"rotate\"}"), ClickCraftingTweakButtonAction.Tweak.class));
		assertEquals(ClickCraftingTweakButtonAction.Tweak.BALANCE,
				arguments(bind(action, "{\"tweak\":\"balance\"}"), ClickCraftingTweakButtonAction.Tweak.class));
		assertEquals(ClickCraftingTweakButtonAction.Tweak.CLEAR, arguments(bind(action, "{\"tweak\":\"clear\"}"), ClickCraftingTweakButtonAction.Tweak.class));
		for (String invalid : List.of("{}", "{\"tweak\":0}", "{\"tweak\":\"transfer\"}", "{\"tweak\":\"rotate\",\"extra\":true}")) {
			assertThrows(IllegalArgumentException.class, () -> bind(action, invalid), invalid);
		}
	}

	@Test
	void reinitializeBindsOnlyAnEmptyObject() {
		var action = new ReinitializeScreenAction();
		assertMetadata(action, "screen.reinitialize", Set.of("minecraft:client"));
		assertEquals(new ReinitializeScreenAction.Arguments(), arguments(bind(action, "{}"), ReinitializeScreenAction.Arguments.class));
		assertThrows(IllegalArgumentException.class, () -> bind(action, "{\"width\":320}"));
	}
}
