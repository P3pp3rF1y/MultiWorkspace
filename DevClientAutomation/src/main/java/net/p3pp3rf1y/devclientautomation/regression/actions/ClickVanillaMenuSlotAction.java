package net.p3pp3rf1y.devclientautomation.regression.actions;

import com.google.gson.JsonObject;
import net.minecraft.client.gui.screens.inventory.CraftingScreen;
import net.minecraft.world.inventory.Slot;
import net.p3pp3rf1y.devclientautomation.input.VirtualInput;

import java.util.Set;

/** 1.20.1 has no vanilla-slot click action; use the production crafting screen instead of menu mutation. */
public final class ClickVanillaMenuSlotAction extends TypedRegressionAction<ClickVanillaMenuSlotAction.Arguments> {
	public record Arguments(int slot) {
	}

	public ClickVanillaMenuSlotAction() {
		super("menu.clickVanillaSlot", "1", Set.of("minecraft:client"));
	}

	@Override
	protected Arguments parseArguments(JsonObject args, String description) {
		requireOnly(args, Set.of("slot"), description);
		return new Arguments(requireNonNegativeInt(args, "slot", description));
	}

	@Override
	protected RegressionActionExecution start(RegressionExecutionContext context, Arguments arguments) {
		return new TickRegressionActionExecution(context) {
			@Override
			public RegressionActionProgress tick() {
				if (!(context.minecraft().screen instanceof CraftingScreen screen)) {
					return fail("A real crafting screen is not active");
				}
				if (arguments.slot() >= screen.getMenu().slots.size()) {
					return fail("Vanilla crafting menu has no slot " + arguments.slot());
				}
				Slot slot = screen.getMenu().getSlot(arguments.slot());
				VirtualInput.moveToSlot(screen, slot.index);
				if (!VirtualInput.click(screen, screen.getGuiLeft() + slot.x + 8, screen.getGuiTop() + slot.y + 8, 0, 0)) {
					return fail("Vanilla crafting screen did not handle slot click");
				}
				return RegressionActionProgress.PASSED;
			}
		};
	}
}
