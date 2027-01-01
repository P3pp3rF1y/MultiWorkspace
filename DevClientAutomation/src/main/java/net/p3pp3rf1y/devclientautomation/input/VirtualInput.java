package net.p3pp3rf1y.devclientautomation.input;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.input.MouseButtonInfo;
import net.minecraft.world.inventory.Slot;
import net.neoforged.neoforge.client.ClientHooks;
import net.p3pp3rf1y.devclientautomation.mixin.ContainerScreenAccess;
import net.p3pp3rf1y.devclientautomation.mixin.MouseHandlerAccess;

/** Client-thread input through production screen handlers, independent of window focus. */
public final class VirtualInput {
	private VirtualInput() {
	}

	/** Press once and let Minecraft's ordinary held-button processing run until release. */
	public static void pressMouseButton(int button) {
		if (button < 0 || button > 2 || VirtualInputState.heldMouseButton() >= 0) {
			throw new IllegalStateException("Virtual mouse button is invalid or another button is already held");
		}
		Minecraft minecraft = Minecraft.getInstance();
		VirtualInputState.setHeldMouseButton(button);
		VirtualInputState.withVirtualMousePress(
				() -> ((MouseHandlerAccess) minecraft.mouseHandler).pressVirtualButton(minecraft.getWindow().handle(), new MouseButtonInfo(button, 0), 1));
	}

	public static void releaseMouseButton() {
		int button = VirtualInputState.heldMouseButton();
		if (button < 0) {
			return;
		}
		Minecraft minecraft = Minecraft.getInstance();
		try {
			VirtualInputState.withModifiers(0, () -> {
				VirtualInputState.withVirtualMousePress(() -> ((MouseHandlerAccess) minecraft.mouseHandler).pressVirtualButton(minecraft.getWindow().handle(),
						new MouseButtonInfo(button, 0), 0));
				return true;
			});
		} finally {
			VirtualInputState.setHeldMouseButton(-1);
		}
	}

	public static void move(double x, double y) {
		Minecraft minecraft = Minecraft.getInstance();
		MouseHandlerAccess mouse = (MouseHandlerAccess) minecraft.mouseHandler;
		mouse.setVirtualX(VirtualInputState.toWindow(x, minecraft.getWindow().getScreenWidth(), minecraft.getWindow().getGuiScaledWidth()));
		mouse.setVirtualY(VirtualInputState.toWindow(y, minecraft.getWindow().getScreenHeight(), minecraft.getWindow().getGuiScaledHeight()));
		if (minecraft.gui.screen() != null) {
			minecraft.gui.screen().mouseMoved(x, y);
			if (minecraft.gui.screen() instanceof AbstractContainerScreen<?> container) {
				ContainerScreenAccess access = (ContainerScreenAccess) container;
				access.setVirtualHoveredSlot(access.findVirtualSlot(x, y));
			}
		}
	}

	/** Dispatches a held-button drag through the same screen hooks Minecraft uses for accumulated mouse movement. */
	public static boolean drag(Screen screen, double x, double y, int button, double deltaX, double deltaY) {
		if (VirtualInputState.heldMouseButton() != button) {
			throw new IllegalStateException("Virtual mouse button " + button + " is not held");
		}
		return VirtualInputState.withModifiers(0, () -> {
			move(x, y);
			MouseButtonEvent event = new MouseButtonEvent(x, y, new MouseButtonInfo(button, 0));
			boolean handled = ClientHooks.onScreenMouseDragPre(screen, event, deltaX, deltaY);
			if (!handled) {
				handled = screen.mouseDragged(event, deltaX, deltaY);
				if (!handled) {
					ClientHooks.onScreenMouseDragPost(screen, event, deltaX, deltaY);
				}
			}
			screen.afterMouseMove();
			return handled;
		});
	}

	public static void clearHover() {
		move(-100, -100);
	}

	/** Dispatches a complete press/release through the configured key mapping. */
	public static void pressKey(KeyMapping keyMapping) {
		InputConstants.Key key = keyMapping.getKey();
		KeyMapping.set(key, true);
		try {
			KeyMapping.click(key);
		} finally {
			KeyMapping.set(key, false);
		}
	}

	public static void moveToSlot(AbstractContainerScreen<?> screen, int menuSlot) {
		Slot slot = screen.getMenu().getSlot(menuSlot);
		move(screen.getGuiLeft() + slot.x + 8, screen.getGuiTop() + slot.y + 8);
		if (screen.getSlotUnderMouse() != slot) {
			throw new IllegalStateException("Virtual input did not hit menu slot " + menuSlot);
		}
	}

	public static boolean click(Screen screen, double x, double y, int button, int modifiers) {
		return click(screen, x, y, button, modifiers, false);
	}

	public static boolean click(Screen screen, double x, double y, int button, int modifiers, boolean doubleClick) {
		move(x, y);
		return VirtualInputState.withModifiers(modifiers, () -> {
			screen.afterMouseAction();
			MouseButtonEvent event = new MouseButtonEvent(x, y, new MouseButtonInfo(button, modifiers));
			boolean handled = ClientHooks.onScreenMouseClickedPre(screen, event, doubleClick);
			if (!handled) {
				handled = ClientHooks.onScreenMouseClickedPost(screen, event, doubleClick, screen.mouseClicked(event, doubleClick));
			}
			if (!ClientHooks.onScreenMouseReleasedPre(screen, event)) {
				ClientHooks.onScreenMouseReleasedPost(screen, event, screen.mouseReleased(event));
			}
			return handled;
		});
	}
}
