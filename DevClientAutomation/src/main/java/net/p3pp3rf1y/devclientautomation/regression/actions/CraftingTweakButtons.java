package net.p3pp3rf1y.devclientautomation.regression.actions;

import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;

import java.util.Comparator;
import java.util.List;

final class CraftingTweakButtons {
	private static final String TWEAK_BUTTON_CLASS = "net.blay09.mods.craftingtweaks.client.GuiTweakButton";

	private CraftingTweakButtons() {
	}

	static List<Button> on(Screen screen) {
		// DevClientAutomation does not link to the optional mod; identify its own widget type.
		return screen.children().stream().filter(Button.class::isInstance).map(Button.class::cast)
				.filter(button -> button.getClass().getSuperclass().getName().equals(TWEAK_BUTTON_CLASS)).sorted(Comparator.comparingInt(Button::getY))
				.toList();
	}
}
