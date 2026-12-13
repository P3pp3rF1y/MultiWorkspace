package net.p3pp3rf1y.devclientautomation.regression.actions;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;

import static net.p3pp3rf1y.devclientautomation.regression.actions.RegressionActionTestSupport.arguments;
import static net.p3pp3rf1y.devclientautomation.regression.actions.RegressionActionTestSupport.assertMetadata;
import static net.p3pp3rf1y.devclientautomation.regression.actions.RegressionActionTestSupport.bind;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CraftingTweakActionsTest {
	private static final Set<String> COMPAT_DEPENDENCIES = Set.of("minecraft:client", "sophisticatedcore", "craftingtweaks");
	private static final Path CLICK_ACTION_SOURCE = Path
			.of("src/main/java/net/p3pp3rf1y/devclientautomation/regression/actions/ClickCraftingTweakButtonAction.java");
	private static final String LEFT_BUTTON_CLICK = "VirtualInput.click(screen, x, y, InputConstants.MOUSE_BUTTON_LEFT, 0)";
	private static final String OLD_BUTTON_ZERO_CLICK = "VirtualInput.click(screen, x, y, 0, 0)";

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
	void clickDispatchesLeftButtonWithZeroModifiersAtLiveWidgetCenterAndChecksFocus() throws IOException {
		assertTrue(usesLiveWidgetLeftClick(Files.readString(CLICK_ACTION_SOURCE)));
	}

	@Test
	void clickDispatchSourceGuardRejectsOldLiteralButtonZero() throws IOException {
		String source = Files.readString(CLICK_ACTION_SOURCE);
		String oldButtonZero = source.replace(LEFT_BUTTON_CLICK, OLD_BUTTON_ZERO_CLICK);
		assertNotEquals(source, oldButtonZero);
		assertFalse(usesLiveWidgetLeftClick(oldButtonZero));
	}

	private static boolean usesLiveWidgetLeftClick(String source) {
		return source.contains("Button button = buttons.get(tweak.ordinal());") && source.contains("double x = button.getX() + button.getWidth() / 2.0;")
				&& source.contains("double y = button.getY() + button.getHeight() / 2.0;")
				&& source.contains("return " + LEFT_BUTTON_CLICK + " && screen.getFocused() == button") && !source.contains(OLD_BUTTON_ZERO_CLICK);
	}

	@Test
	void reinitializeBindsOnlyAnEmptyObject() {
		var action = new ReinitializeScreenAction();
		assertMetadata(action, "screen.reinitialize", Set.of("minecraft:client"));
		assertEquals(new ReinitializeScreenAction.Arguments(), arguments(bind(action, "{}"), ReinitializeScreenAction.Arguments.class));
		assertThrows(IllegalArgumentException.class, () -> bind(action, "{\"width\":320}"));
	}
}
