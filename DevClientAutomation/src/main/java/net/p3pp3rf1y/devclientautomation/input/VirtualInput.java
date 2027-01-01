package net.p3pp3rf1y.devclientautomation.input;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.input.MouseButtonInfo;
import net.minecraft.world.inventory.Slot;
import net.neoforged.neoforge.client.ClientHooks;
import net.p3pp3rf1y.devclientautomation.mixin.MouseHandlerAccess;
import org.lwjgl.sdl.SDLKeyboard;

/** Client-thread input through production screen handlers, independent of window focus. */
public final class VirtualInput {

	private VirtualInput() {
	}

	/** Press once and let Minecraft's ordinary held-button processing run until release. */
	public static void pressMouseButton(int button) {
		if (button < InputConstants.MOUSE_BUTTON_LEFT || button > InputConstants.MOUSE_BUTTON_RIGHT || VirtualInputState.heldMouseButton() >= 0) {
			throw new IllegalStateException("Virtual mouse button is invalid or another button is already held");
		}
		Minecraft minecraft = Minecraft.getInstance();
		VirtualInputState.setHeldMouseButton(button);
		VirtualInputState.withVirtualMousePress(() -> minecraft.mouseHandler.onButton(minecraft.getWindow().handle(), new MouseButtonInfo(button, 0), 1));
	}

	public static void releaseMouseButton() {
		int button = VirtualInputState.heldMouseButton();
		if (button < 0) {
			return;
		}
		Minecraft minecraft = Minecraft.getInstance();
		try {
			VirtualInputState.withModifiers(0, () -> {
				VirtualInputState
						.withVirtualMousePress(() -> minecraft.mouseHandler.onButton(minecraft.getWindow().handle(), new MouseButtonInfo(button, 0), 0));
				return true;
			});
		} finally {
			VirtualInputState.setHeldMouseButton(-1);
		}
	}

	public static void move(double x, double y) {
		movePointer(x, y);
	}

	/** Move only the pointer. Container screens resolve the hovered slot from these coordinates on demand. */
	public static void movePointer(double x, double y) {
		Minecraft minecraft = Minecraft.getInstance();
		MouseHandlerAccess mouse = (MouseHandlerAccess) minecraft.mouseHandler;
		mouse.setVirtualX(VirtualInputState.toWindow(x, minecraft.getWindow().getScreenWidth(), minecraft.getWindow().getGuiScaledWidth()));
		mouse.setVirtualY(VirtualInputState.toWindow(y, minecraft.getWindow().getScreenHeight(), minecraft.getWindow().getGuiScaledHeight()));
		if (minecraft.gui.screen() != null) {
			minecraft.gui.screen().mouseMoved(x, y);
		}
	}

	/** Dispatches a held-button drag through the same screen hooks Minecraft uses for accumulated mouse movement. */
	public static boolean drag(Screen screen, double x, double y, int button, double deltaX, double deltaY) {
		return dragPointer(screen, x, y, button, deltaX, deltaY);
	}

	public static boolean dragPointer(Screen screen, double x, double y, int button, double deltaX, double deltaY) {
		if (VirtualInputState.heldMouseButton() != button) {
			throw new IllegalStateException("Virtual mouse button " + button + " is not held");
		}
		return VirtualInputState.withModifiers(0, () -> {
			movePointer(x, y);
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

	/** Sends the configured key to the screen through NeoForge's cancellable pre-hook. */
	public static boolean pressScreenKey(Screen screen, KeyMapping mapping) {
		KeyEvent event = configuredKeyEvent(mapping);
		return VirtualInputState.withModifiers(0, () -> ClientHooks.onScreenKeyPressedPre(screen, event) || screen.keyPressed(event));
	}

	/** Runs the keyboard handler so uncancelled screen input can reach the global input event. */
	public static void pressKeyboardKey(KeyMapping mapping) {
		Minecraft minecraft = Minecraft.getInstance();
		KeyEvent event = configuredKeyEvent(mapping);
		long handle = minecraft.getWindow().handle();
		VirtualInputState.withModifiers(0, () -> {
			try {
				minecraft.keyboardHandler.keyPress(handle, 1, event);
			} finally {
				minecraft.keyboardHandler.keyPress(handle, 0, event);
			}
			return null;
		});
	}

	private static KeyEvent configuredKeyEvent(KeyMapping mapping) {
		if (mapping.isUnbound() || mapping.getKey().getType() != InputConstants.Type.KEYBOARD) {
			throw new IllegalStateException("A bound keyboard key is required for virtual screen input");
		}
		int key = mapping.getKey().getValue();
		return new KeyEvent(key, SDLKeyboard.SDL_GetKeyFromScancode(key, (short) 0, false), 0, false);
	}

	public static void moveToSlot(AbstractContainerScreen<?> screen, int menuSlot) {
		Slot slot = screen.getMenu().getSlot(menuSlot);
		move(screen.getLeftPos() + slot.x + 8, screen.getTopPos() + slot.y + 8);
		if (screen.getRawHoveredSlot() != slot) {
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
