package net.p3pp3rf1y.devclientautomation.regression.actions;

import com.google.gson.JsonObject;
import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.gui.components.Button;
import net.p3pp3rf1y.devclientautomation.input.VirtualInput;
import net.p3pp3rf1y.sophisticatedcore.client.gui.StorageScreenBase;

import java.util.List;
import java.util.Set;

public final class ClickCraftingTweakButtonAction extends TypedRegressionAction<ClickCraftingTweakButtonAction.Tweak> {
	enum Tweak {
		ROTATE, BALANCE, CLEAR
	}

	public ClickCraftingTweakButtonAction() {
		super("menu.clickCraftingTweakButton", "1", Set.of("minecraft:client", "sophisticatedcore", "craftingtweaks"));
	}

	@Override
	protected Tweak parseArguments(JsonObject args, String description) {
		requireOnly(args, Set.of("tweak"), description);
		return switch (requireString(args, "tweak", description)) {
			case "rotate" -> Tweak.ROTATE;
			case "balance" -> Tweak.BALANCE;
			case "clear" -> Tweak.CLEAR;
			default -> throw new IllegalArgumentException("Argument tweak on " + description + " must be rotate, balance, or clear");
		};
	}

	@Override
	protected RegressionActionExecution start(RegressionExecutionContext context, Tweak tweak) {
		return new TickRegressionActionExecution(context) {
			@Override
			public RegressionActionProgress tick() {
				if (!(context.minecraft().gui.screen() instanceof StorageScreenBase<?> screen)) {
					return fail("Storage screen is not active for Crafting Tweaks button click");
				}
				List<Button> buttons = CraftingTweakButtons.on(screen);
				if (buttons.size() != Tweak.values().length) {
					return fail("Expected three Crafting Tweaks buttons before clicking " + tweak + ", found " + buttons.size());
				}
				Button button = buttons.get(tweak.ordinal());
				double x = button.getX() + button.getWidth() / 2.0;
				double y = button.getY() + button.getHeight() / 2.0;
				return VirtualInput.click(screen, x, y, InputConstants.MOUSE_BUTTON_LEFT, 0) && screen.getFocused() == button
						? RegressionActionProgress.PASSED
						: fail("Screen did not dispatch the click to Crafting Tweaks button " + tweak);
			}
		};
	}
}
