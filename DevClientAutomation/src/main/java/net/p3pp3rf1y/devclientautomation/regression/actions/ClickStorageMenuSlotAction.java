package net.p3pp3rf1y.devclientautomation.regression.actions;

import com.google.gson.JsonObject;
import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.world.inventory.Slot;
import net.p3pp3rf1y.devclientautomation.input.VirtualInput;
import net.p3pp3rf1y.sophisticatedcore.client.gui.StorageScreenBase;
import net.p3pp3rf1y.sophisticatedcore.common.gui.StorageContainerMenuBase;

import java.util.Map;
import java.util.Set;

public final class ClickStorageMenuSlotAction extends TypedRegressionAction<ClickStorageMenuSlotAction.Arguments> {
	private static final String DOUBLE_CLICK = "doubleClick";

	public record Arguments(String area, int slot, String click) {
	}

	public ClickStorageMenuSlotAction() {
		super("menu.clickStorageSlot", "2", Set.of("minecraft:client", "sophisticatedcore"));
	}

	@Override
	protected Arguments parseArguments(JsonObject args, String description) {
		requireOnly(args, Set.of("area", "slot", "click"), description);
		String area = requireString(args, "area", description);
		String click = requireString(args, "click", description);
		if (!Set.of("storage", "player", "upgrade", "extra").contains(area) || !Set.of("pickup", "quickMove", DOUBLE_CLICK).contains(click)) {
			throw new IllegalArgumentException("Unsupported storage menu area or click on " + description);
		}
		int slot = optionalNonNegativeInt(args, "slot", 0, description);
		if (area.equals("player") && slot > 35) {
			throw new IllegalArgumentException("Player slot must be from 0 through 35 on " + description);
		}
		return new Arguments(area, slot, click);
	}

	@Override
	protected RegressionActionExecution start(RegressionExecutionContext context, Arguments arguments) {
		return new TickRegressionActionExecution(context) {
			@Override
			public RegressionActionProgress tick() {
				if (!(context.minecraft().gui.screen() instanceof StorageScreenBase<?> screen)
						|| !(context.minecraft().player.containerMenu instanceof StorageContainerMenuBase<?> menu) || screen.getMenu() != menu) {
					return fail("Storage menu is not active");
				}
				int slot = switch (arguments.area()) {
					case "player" -> menu.getNumberOfStorageInventorySlots() + (arguments.slot() < 9 ? 27 + arguments.slot() : arguments.slot() - 9);
					case "upgrade" -> menu.getInventorySlotsSize() + arguments.slot();
					case "extra" -> menu.getNumberOfStorageInventorySlots() + 36 + arguments.slot();
					default -> arguments.slot();
				};
				if (arguments.area().equals("upgrade") && arguments.slot() >= menu.getNumberOfUpgradeSlots()
						|| arguments.area().equals("storage") && arguments.slot() >= menu.getNumberOfStorageInventorySlots()
						|| arguments.area().equals("extra") && arguments.slot() >= menu.getExtraSlots().size()) {
					return fail("Storage menu has no requested slot");
				}
				String slotBefore = menu.getSlot(slot).getItem().toString();
				String cursorBefore = menu.getCarried().toString();
				Slot target = menu.getSlot(slot);
				int clicks = arguments.click().equals(DOUBLE_CLICK) ? 2 : 1;
				// Dispatch both full clicks in one tick, marking only the second press as a double-click.
				for (int click = 1; click <= clicks; click++) {
					if (context.minecraft().gui.screen() != screen || context.minecraft().player.containerMenu != menu || menu.getSlot(slot) != target) {
						return failAssertion("Storage screen, menu or target slot changed before click " + click);
					}
					int x = screen.getLeftPos() + target.x + 8;
					int y = screen.getTopPos() + target.y + 8;
					VirtualInput.movePointer(x, y);
					Slot hovered = screen.getRawHoveredSlot();
					if (hovered != target) {
						return fail("Virtual input did not hit menu slot " + slot + " at " + x + "," + y + " in " + screen.width + "x" + screen.height
								+ " (active=" + target.isActive() + ", hovered=" + (hovered == null ? "none" : hovered.index) + ")");
					}
					if (!VirtualInput.click(screen, x, y, InputConstants.MOUSE_BUTTON_LEFT,
							arguments.click().equals("quickMove") ? InputConstants.MOD_SHIFT : 0, click == 2)) {
						return fail("Storage slot click " + click + " was not handled by the screen");
					}
				}
				observe(Map.of("menuId", menu.containerId, "slot", slot, "area", arguments.area(), "inventorySlot", arguments.slot(), "click",
						arguments.click(), "slotBefore", slotBefore, "cursorBefore", cursorBefore),
						Map.of("slotAfter", menu.getSlot(slot).getItem().toString(), "cursorAfter", menu.getCarried().toString()));
				return RegressionActionProgress.PASSED;
			}
		};
	}
}
