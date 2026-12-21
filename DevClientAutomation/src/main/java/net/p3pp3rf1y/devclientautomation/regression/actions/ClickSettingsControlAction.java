package net.p3pp3rf1y.devclientautomation.regression.actions;

import com.google.gson.JsonObject;
import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.input.MouseButtonInfo;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.Slot;
import net.p3pp3rf1y.devclientautomation.regression.actions.AssertSettingsSelectionAction.ScreenSample;
import net.p3pp3rf1y.sophisticatedcore.client.gui.SettingsScreen;
import net.p3pp3rf1y.sophisticatedcore.client.gui.Tab;
import net.p3pp3rf1y.sophisticatedcore.common.gui.SettingsContainerMenu;
import net.p3pp3rf1y.sophisticatedcore.settings.itemdisplay.ItemDisplaySettingsTab;
import net.p3pp3rf1y.sophisticatedcore.settings.memory.MemorySettingsTab;

import javax.annotation.Nullable;

import java.util.Set;
import java.util.function.Supplier;

import static net.p3pp3rf1y.devclientautomation.regression.actions.AssertSettingsSelectionAction.ABSENT;
import static net.p3pp3rf1y.devclientautomation.regression.actions.AssertSettingsSelectionAction.UNAVAILABLE;

public final class ClickSettingsControlAction extends TypedRegressionAction<ClickSettingsControlAction.Arguments> {
	public enum Operation {
		MEMORY, DISPLAY, SLOT
	}

	public record Arguments(Operation operation, int slot) {
	}

	private record SlotSample(int index, int containerSlot, int x, int y) {
		static SlotSample read(Slot slot) {
			return new SlotSample(slot.index, slot.getContainerSlot(), slot.x, slot.y);
		}
	}

	private record BeforeClick(int x, int y, ScreenSample screen, ScreenSample receiver, Object intendedTab, Object intendedStorageListSlot,
			Object geometricGhostCandidate) {
	}

	private record AfterClick(ScreenSample screen, boolean screenChanged, Object menuChanged) {
	}

	private record ClickSample(BeforeClick pre, Object pressHandled, Object releaseHandled, Object post) {
	}

	public ClickSettingsControlAction() {
		super("menu.clickSettingsControl", "1", Set.of("minecraft:client", "sophisticatedcore"));
	}

	@Override
	protected Arguments parseArguments(JsonObject args, String description) {
		requireOnly(args, Set.of("operation", "slot"), description);
		Operation operation = switch (requireString(args, "operation", description)) {
			case "memory" -> Operation.MEMORY;
			case "display" -> Operation.DISPLAY;
			case "slot" -> Operation.SLOT;
			default -> throw new IllegalArgumentException(description + " has an unknown settings operation");
		};
		return new Arguments(operation, optionalNonNegativeInt(args, "slot", 0, description));
	}

	@Override
	protected RegressionActionExecution start(RegressionExecutionContext context, Arguments arguments) {
		return start(context, arguments, () -> context.minecraft().gui.screen());
	}

	private static Object ghostCandidate(SettingsScreen screen, int x, int y) {
		SettingsContainerMenu<?> menu = screen.getMenu();
		if (menu == null || menu.ghostSlots == null) {
			return UNAVAILABLE;
		}
		for (Slot slot : menu.ghostSlots) {
			if (screen.isMouseOverSlot(slot, x, y) && slot.isActive()) {
				return SlotSample.read(slot);
			}
		}
		return ABSENT;
	}

	RegressionActionExecution start(RegressionExecutionContext context, Arguments arguments, Supplier<Screen> activeScreen) {
		return new TickRegressionActionExecution(context) {
			private int ticks;

			@Override
			public RegressionActionProgress tick() {
				if (ticks++ == 0) {
					if (!(activeScreen.get() instanceof SettingsScreen screen)) {
						return fail("Settings screen is not open");
					}
					int x;
					int y;
					@Nullable
					Slot intendedSlot = null;
					@Nullable
					Tab intendedTab = null;
					if (arguments.operation() == Operation.SLOT) {
						Slot slot = screen.getMenu().getStorageInventorySlots().get(arguments.slot());
						intendedSlot = slot;
						x = screen.getLeftPos() + slot.x + 8;
						y = screen.getTopPos() + slot.y + 8;
					} else {
						Tab tab = screen.getSettingsTabControl().children().stream()
								.filter(child -> arguments.operation() == Operation.MEMORY
										? child instanceof MemorySettingsTab
										: child instanceof ItemDisplaySettingsTab)
								.map(Tab.class::cast).findFirst().orElseThrow(() -> new IllegalStateException("Settings tab is missing"));
						intendedTab = tab;
						x = tab.getX() + 8;
						y = tab.getTopY() + 12;
					}
					screen.mouseMoved(x, y);
					Screen before = activeScreen.get();
					AbstractContainerMenu beforeMenu = before instanceof AbstractContainerScreen<?> container ? container.getMenu() : null;
					ScreenSample beforeSample = ScreenSample.read(before, beforeMenu);
					BeforeClick pre = new BeforeClick(x, y, beforeSample, before == screen ? beforeSample : ScreenSample.read(screen),
							intendedTab == null ? UNAVAILABLE : intendedTab.getClass().getName(),
							intendedSlot == null ? UNAVAILABLE : SlotSample.read(intendedSlot), ghostCandidate(screen, x, y));
					observe(arguments, new ClickSample(pre, UNAVAILABLE, UNAVAILABLE, UNAVAILABLE));
					MouseButtonEvent event = new MouseButtonEvent(x, y, new MouseButtonInfo(InputConstants.MOUSE_BUTTON_LEFT, 0));
					Object press = UNAVAILABLE;
					Object release = UNAVAILABLE;
					Object post = UNAVAILABLE;
					try {
						press = screen.mouseClicked(event, false);
						release = screen.mouseReleased(event);
						Screen current = activeScreen.get();
						AbstractContainerMenu currentMenu = current instanceof AbstractContainerScreen<?> container ? container.getMenu() : null;
						post = new AfterClick(ScreenSample.read(current, currentMenu), current != before,
								beforeMenu == null || currentMenu == null ? UNAVAILABLE : currentMenu != beforeMenu);
					} finally {
						observe(arguments, new ClickSample(pre, press, release, post));
					}
				}
				return ticks >= 4 ? RegressionActionProgress.PASSED : RegressionActionProgress.WAITING;
			}
		};
	}
}
