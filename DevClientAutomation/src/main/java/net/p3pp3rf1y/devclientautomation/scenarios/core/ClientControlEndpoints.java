package net.p3pp3rf1y.devclientautomation.scenarios.core;

import com.google.gson.JsonObject;
import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.blaze3d.platform.NativeImage;
import com.sun.net.httpserver.HttpExchange;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.permissions.LevelBasedPermissionSet;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.p3pp3rf1y.devclientautomation.bridge.AutomationRuntime;
import net.p3pp3rf1y.devclientautomation.bridge.EndpointRegistry;
import net.p3pp3rf1y.devclientautomation.demo.PresentationNativeInput;
import net.p3pp3rf1y.devclientautomation.input.BackgroundInputPolicy;
import net.p3pp3rf1y.devclientautomation.input.VirtualInput;
import net.p3pp3rf1y.devclientautomation.input.VirtualInputState;
import net.p3pp3rf1y.devclientautomation.mixin.MouseHandlerAccess;
import net.p3pp3rf1y.sophisticatedbackpacks.common.gui.BackpackContainer;
import net.p3pp3rf1y.sophisticatedbackpacks.upgrades.mobcatcher.CapturedMob;
import net.p3pp3rf1y.sophisticatedbackpacks.upgrades.mobcatcher.MobCatcherStorage;
import org.lwjgl.sdl.SDLKeyboard;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.BooleanSupplier;

import static net.p3pp3rf1y.devclientautomation.bridge.HttpJson.bool;
import static net.p3pp3rf1y.devclientautomation.bridge.HttpJson.integer;
import static net.p3pp3rf1y.devclientautomation.bridge.HttpJson.jsonProperty;
import static net.p3pp3rf1y.devclientautomation.bridge.HttpJson.longValue;
import static net.p3pp3rf1y.devclientautomation.bridge.HttpJson.readObject;
import static net.p3pp3rf1y.devclientautomation.bridge.HttpJson.requireMethod;
import static net.p3pp3rf1y.devclientautomation.bridge.HttpJson.sendJson;
import static net.p3pp3rf1y.devclientautomation.bridge.HttpJson.sendJsonHandling;
import static net.p3pp3rf1y.devclientautomation.bridge.HttpJson.string;

public final class ClientControlEndpoints {
	private static final Logger LOGGER = LoggerFactory.getLogger("devclientautomation");

	private ClientControlEndpoints() {
	}

	public static void register(EndpointRegistry endpoints) {
		endpoints.register("/state", ClientControlEndpoints::state);
		endpoints.register("/screen", ClientControlEndpoints::screen);
		endpoints.register("/click-widget", ClientControlEndpoints::clickWidget);
		endpoints.register("/key", ClientControlEndpoints::key);
		endpoints.register("/mouse/move", ClientControlEndpoints::moveMouse);
		endpoints.register("/mouse/clear-hover", ClientControlEndpoints::clearHover);
		endpoints.register("/mouse/click", ClientControlEndpoints::clickMouse);
		endpoints.register("/command", ClientControlEndpoints::command);
		endpoints.register("/screen/move-to-slot", ClientControlEndpoints::moveToSlot);
		endpoints.register("/screen/throw-slot", ClientControlEndpoints::throwSlot);
		endpoints.register("/presentation/window/maximize", ClientControlEndpoints::maximizeWindow);
		endpoints.register("/wait", ClientControlEndpoints::waitFor);
		endpoints.register("/client/shutdown-world", ClientControlEndpoints::shutdownWorld);
		endpoints.register("/client/stop", ClientControlEndpoints::stopClient);
		endpoints.register("/screenshot", ClientControlEndpoints::screenshot);
	}

	private static void state(HttpExchange exchange) throws IOException {
		requireMethod(exchange, "GET");
		sendJsonHandling(exchange, LOGGER, () -> AutomationRuntime.runOnClient(ClientControlEndpoints::buildStateJson));
	}

	private static void screen(HttpExchange exchange) throws IOException {
		requireMethod(exchange, "GET");
		sendJsonHandling(exchange, LOGGER, () -> AutomationRuntime.runOnClient(ClientControlEndpoints::buildScreenJson));
	}

	private static void clickWidget(HttpExchange exchange) throws IOException {
		requireMethod(exchange, "POST");
		JsonObject request = readObject(exchange);
		String text = string(request, "text", "");
		boolean contains = bool(request, "contains", false);
		int button = integer(request, "button", InputConstants.MOUSE_BUTTON_LEFT);
		int index = integer(request, "index", -1);
		sendJson(exchange, AutomationRuntime.runOnClient(() -> clickWidget(text, contains, button, index)));
	}

	private static void key(HttpExchange exchange) throws IOException {
		requireMethod(exchange, "POST");
		JsonObject request = readObject(exchange);
		String key = string(request, "key", "");
		boolean ctrl = bool(request, "ctrl", false);
		boolean shift = bool(request, "shift", false);
		boolean alt = bool(request, "alt", false);
		sendJson(exchange, AutomationRuntime.runOnClient(() -> pressKey(key, ctrl, shift, alt)));
	}

	private static void moveMouse(HttpExchange exchange) throws IOException {
		requireMethod(exchange, "POST");
		JsonObject request = readObject(exchange);
		String position = string(request, "position", "");
		int x = integer(request, "x", -1);
		int y = integer(request, "y", -1);
		sendJson(exchange, AutomationRuntime.runOnClient(() -> moveMouse(position, x, y)));
	}

	private static void clickMouse(HttpExchange exchange) throws IOException {
		requireMethod(exchange, "POST");
		JsonObject request = readObject(exchange);
		int x = integer(request, "x", -1);
		int y = integer(request, "y", -1);
		int button = integer(request, "button", InputConstants.MOUSE_BUTTON_LEFT);
		boolean shift = bool(request, "shift", false);
		sendJsonHandling(exchange, LOGGER, () -> AutomationRuntime.runOnClient(() -> clickMouse(x, y, button, shift)));
	}

	private static void command(HttpExchange exchange) throws IOException {
		requireMethod(exchange, "POST");
		String command = string(readObject(exchange), "command", "");
		sendJsonHandling(exchange, LOGGER, () -> AutomationRuntime.runOnServer(player -> runCommand(player, command)));
	}

	private static void moveToSlot(HttpExchange exchange) throws IOException {
		requireMethod(exchange, "POST");
		int menuSlot = integer(readObject(exchange), "menuSlot", -1);
		sendJson(exchange, AutomationRuntime.runOnClient(() -> moveToSlot(menuSlot)));
	}

	private static void throwSlot(HttpExchange exchange) throws IOException {
		requireMethod(exchange, "POST");
		JsonObject request = readObject(exchange);
		int menuSlot = integer(request, "menuSlot", -1);
		boolean fullStack = bool(request, "fullStack", true);
		sendJson(exchange, AutomationRuntime.runOnClient(() -> throwSlot(menuSlot, fullStack)));
	}

	private static void maximizeWindow(HttpExchange exchange) throws IOException {
		requireMethod(exchange, "POST");
		sendJsonHandling(exchange, LOGGER, () -> AutomationRuntime.runOnClient(() -> {
			PresentationNativeInput.maximize();
			return "{\"ok\":true}";
		}));
	}

	private static void clearHover(HttpExchange exchange) throws IOException {
		requireMethod(exchange, "POST");
		sendJson(exchange, AutomationRuntime.runOnClient(() -> {
			VirtualInput.clearHover();
			return "{\"ok\":true,\"virtual\":true,\"hoverCleared\":true}";
		}));
	}

	private static void waitFor(HttpExchange exchange) throws IOException {
		requireMethod(exchange, "POST");
		JsonObject request = readObject(exchange);
		String condition = string(request, "condition", "");
		String screen = string(request, "screen", "");
		long timeoutMs = longValue(request, "timeoutMs", 60_000L);

		long deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(timeoutMs);
		BooleanSupplier conditionChecker = () -> AutomationRuntime.runOnClient(() -> matchesCondition(condition, screen));
		while (System.nanoTime() < deadline) {
			if (conditionChecker.getAsBoolean()) {
				sendJson(exchange, "{\"ok\":true,\"timedOut\":false}");
				return;
			}
			sleep(100);
		}
		sendJson(exchange, "{\"ok\":false,\"timedOut\":true}");
	}

	private static void stopClient(HttpExchange exchange) throws IOException {
		requireMethod(exchange, "POST");
		sendJson(exchange, "{\"ok\":true,\"stopping\":true}");
		Minecraft.getInstance().execute(() -> Minecraft.getInstance().stop());
	}

	private static void shutdownWorld(HttpExchange exchange) throws IOException {
		requireMethod(exchange, "POST");
		sendJsonHandling(exchange, LOGGER, () -> {
			MinecraftServer server = AutomationRuntime.runOnClient(Minecraft.getInstance()::getSingleplayerServer);
			if (server == null) {
				throw new IllegalStateException("Singleplayer server is not loaded");
			}
			server.halt(true);
			return "{\"ok\":true,\"shutdown\":true}";
		});
	}

	private static void screenshot(HttpExchange exchange) throws IOException {
		requireMethod(exchange, "GET");
		CompletableFuture<byte[]> screenshot = AutomationRuntime.runOnClient(() -> {
			CompletableFuture<byte[]> future = new CompletableFuture<>();
			Screenshot.takeScreenshot(Minecraft.getInstance().gameRenderer.mainRenderTarget(), image -> {
				try (NativeImage nativeImage = image) {
					Path screenshotPath = Files.createTempFile("dev-client-automation-screenshot", ".png");
					try {
						nativeImage.writeToFile(screenshotPath);
						future.complete(Files.readAllBytes(screenshotPath));
					} finally {
						Files.deleteIfExists(screenshotPath);
					}
				} catch (IOException e) {
					future.completeExceptionally(new IllegalStateException("Failed to capture screenshot", e));
				}
			});
			return future;
		});
		byte[] bytes;
		try {
			bytes = screenshot.get(30, TimeUnit.SECONDS);
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
			throw new IllegalStateException("Interrupted while waiting for screenshot", e);
		} catch (ExecutionException e) {
			throw new IllegalStateException("Failed to capture screenshot", e.getCause());
		} catch (TimeoutException e) {
			throw new IllegalStateException("Timed out while waiting for screenshot", e);
		}
		exchange.getResponseHeaders().set("Content-Type", "image/png");
		exchange.sendResponseHeaders(200, bytes.length);
		try (OutputStream outputStream = exchange.getResponseBody()) {
			outputStream.write(bytes);
		}
	}

	private static String buildStateJson() {
		Minecraft minecraft = Minecraft.getInstance();
		Screen screen = minecraft.gui.screen();
		return "{" + jsonProperty("screenClass", screen == null ? null : screen.getClass().getName()) + ","
				+ jsonProperty("screenSimpleName", screen == null ? null : screen.getClass().getSimpleName()) + ","
				+ jsonProperty("screenTitle", screen == null ? null : screen.getTitle().getString()) + ","
				+ jsonProperty("gameDirectory", minecraft.gameDirectory.getAbsolutePath()) + "," + "\"inWorld\":" + (minecraft.level != null) + ","
				+ "\"playerLoaded\":" + (minecraft.player != null) + ",\"singleplayerServerLoaded\":" + minecraft.hasSingleplayerServer()
				+ ",\"clientLevelLoaded\":" + hasClientLevelLoaded(minecraft) + ",\"windowWidth\":" + minecraft.getWindow().getWidth() + ",\"windowHeight\":"
				+ minecraft.getWindow().getHeight() + ",\"guiWidth\":" + minecraft.getWindow().getGuiScaledWidth() + ",\"guiHeight\":"
				+ minecraft.getWindow().getGuiScaledHeight() + ",\"windowActive\":" + minecraft.isWindowActive() + ",\"mouseGrabbed\":"
				+ minecraft.mouseHandler.isMouseGrabbed() + ",\"virtualMouseX\":" + ((MouseHandlerAccess) minecraft.mouseHandler).getVirtualX()
				+ ",\"virtualMouseY\":" + ((MouseHandlerAccess) minecraft.mouseHandler).getVirtualY() + ",\"playerTick\":"
				+ (minecraft.player == null ? 0 : minecraft.player.tickCount) + ",\"pauseOnLostFocus\":" + minecraft.options.pauseOnLostFocus
				+ ",\"backgroundInput\":" + BackgroundInputPolicy.enabled() + ",\"configuredMasterVolume\":"
				+ minecraft.options.getSoundSourceVolume(SoundSource.MASTER) + ",\"effectiveMasterVolume\":"
				+ minecraft.options.getFinalSoundSourceVolume(SoundSource.MASTER) + ",\"effectiveMusicVolume\":"
				+ minecraft.options.getFinalSoundSourceVolume(SoundSource.MUSIC) + ",\"effectiveBlocksVolume\":"
				+ minecraft.options.getFinalSoundSourceVolume(SoundSource.BLOCKS) + ",\"effectiveRecordsVolume\":"
				+ minecraft.options.getFinalSoundSourceVolume(SoundSource.RECORDS) + "}";
	}

	static boolean hasClientLevelLoaded(Minecraft minecraft) {
		return minecraft.getConnection() != null && minecraft.getConnection().hasClientLoaded();
	}

	private static String buildScreenJson() {
		Minecraft minecraft = Minecraft.getInstance();
		Screen screen = minecraft.gui.screen();
		StringBuilder json = new StringBuilder("{");
		json.append(jsonProperty("screenClass", screen == null ? null : screen.getClass().getName())).append(',');
		json.append(jsonProperty("screenSimpleName", screen == null ? null : screen.getClass().getSimpleName())).append(',');
		json.append(jsonProperty("title", screen == null ? null : screen.getTitle().getString())).append(',');
		json.append("\"slots\":[");
		if (screen instanceof AbstractContainerScreen<?> containerScreen) {
			boolean first = true;
			for (int i = 0; i < containerScreen.getMenu().slots.size(); i++) {
				Slot slot = containerScreen.getMenu().slots.get(i);
				if (!first) {
					json.append(',');
				}
				first = false;
				ItemStack stack = slot.getItem();
				json.append('{').append("\"menuSlot\":").append(i).append(',').append("\"containerSlot\":").append(slot.getSlotIndex()).append(',')
						.append("\"x\":").append(containerScreen.getLeftPos() + slot.x).append(',').append("\"y\":")
						.append(containerScreen.getTopPos() + slot.y).append(',')
						.append(jsonProperty("item", stack.isEmpty() ? null : stack.getHoverName().getString())).append(',').append("\"count\":")
						.append(stack.getCount()).append('}');
			}
		}
		json.append("],");
		json.append("\"widgets\":[");
		if (screen != null) {
			boolean first = true;
			int index = 0;
			for (GuiEventListener child : screen.children()) {
				if (child instanceof AbstractWidget widget) {
					if (!first) {
						json.append(',');
					}
					first = false;
					json.append('{').append("\"index\":").append(index).append(',').append(jsonProperty("type", widget.getClass().getName())).append(',')
							.append(jsonProperty("message", widget.getMessage().getString())).append(',').append("\"x\":").append(widget.getX()).append(',')
							.append("\"y\":").append(widget.getY()).append(',').append("\"width\":").append(widget.getWidth()).append(',').append("\"height\":")
							.append(widget.getHeight()).append(',').append("\"active\":").append(widget.active).append(',').append("\"visible\":")
							.append(widget.isVisible()).append('}');
				}
				index++;
			}
		}
		json.append("],");
		json.append("\"mobCatcherCapturedMobs\":[");
		if (screen instanceof AbstractContainerScreen<?> containerScreen && containerScreen.getMenu() instanceof BackpackContainer backpackContainer) {
			boolean first = true;
			for (CapturedMob capturedMob : MobCatcherStorage.getCapturedMobs(backpackContainer.getStorageWrapper())) {
				if (capturedMob.slot() >= backpackContainer.getNumberOfStorageInventorySlots()) {
					continue;
				}
				Slot slot = backpackContainer.getSlot(capturedMob.slot());
				int x = containerScreen.getLeftPos() + slot.x - 1;
				int y = containerScreen.getTopPos() + slot.y - 1;
				int width = capturedMob.width() * 18;
				int height = capturedMob.height() * 18;
				if (!first) {
					json.append(',');
				}
				first = false;
				json.append('{').append(jsonProperty("id", capturedMob.id().toString())).append(',')
						.append(jsonProperty("entityType", capturedMob.entityType().toString())).append(',')
						.append(jsonProperty("displayName", capturedMob.displayName())).append(',').append("\"slot\":").append(capturedMob.slot()).append(',')
						.append("\"x\":").append(x).append(',').append("\"y\":").append(y).append(',').append("\"width\":").append(width).append(',')
						.append("\"height\":").append(height).append(',').append("\"releaseX\":").append(x + width / 2).append(',').append("\"releaseY\":")
						.append(y + height / 2).append('}');
			}
		}
		json.append("]}");
		return json.toString();
	}

	private static String clickWidget(String text, boolean contains, int button, int targetIndex) {
		Minecraft minecraft = Minecraft.getInstance();
		Screen screen = minecraft.gui.screen();
		if (screen == null) {
			return "{\"ok\":false,\"error\":\"No screen is open\"}";
		}
		int index = 0;
		for (GuiEventListener child : screen.children()) {
			if (child instanceof AbstractWidget widget && widget.isVisible() && widget.active
					&& (targetIndex == index || targetIndex < 0 && textMatches(widget.getMessage().getString(), text, contains))) {
				double x = widget.getX() + widget.getWidth() / 2.0;
				double y = widget.getY() + widget.getHeight() / 2.0;
				boolean clicked = VirtualInput.click(screen, x, y, button, 0);
				return "{\"ok\":" + clicked + ",\"index\":" + index + ",\"x\":" + x + ",\"y\":" + y + "}";
			}
			index++;
		}
		return "{\"ok\":false,\"error\":\"Widget not found\"}";
	}

	private static String pressKey(String keyName, boolean ctrl, boolean shift, boolean alt) {
		Minecraft minecraft = Minecraft.getInstance();
		int keyCode = keyCode(keyName);
		if (keyCode == InputConstants.UNKNOWN.getValue()) {
			return "{\"ok\":false,\"error\":\"Unknown key\"}";
		}
		if (keyCode == InputConstants.KEY_E && minecraft.gui.screen() == null && minecraft.player != null) {
			minecraft.gui.setScreen(new InventoryScreen(minecraft.player));
			return "{\"ok\":true,\"handled\":true}";
		}
		if (minecraft.gui.screen() != null) {
			int modifiers = (ctrl ? InputConstants.MOD_CONTROL : 0) | (shift ? InputConstants.MOD_SHIFT : 0) | (alt ? InputConstants.MOD_ALT : 0);
			boolean handled = VirtualInputState.withModifiers(modifiers, () -> minecraft.gui.screen()
					.keyPressed(new KeyEvent(keyCode, SDLKeyboard.SDL_GetKeyFromScancode(keyCode, (short) 0, false), modifiers, false)));
			if (!handled && keyCode == InputConstants.KEY_ESCAPE) {
				minecraft.gui.screen().onClose();
				handled = true;
			}
			return "{\"ok\":" + handled + ",\"handled\":" + handled + ",\"modifiers\":" + modifiers + "}";
		}
		return "{\"ok\":false,\"handled\":false,\"error\":\"No screen is open\"}";
	}

	private static String moveToSlot(int menuSlot) {
		Minecraft minecraft = Minecraft.getInstance();
		if (!(minecraft.gui.screen() instanceof AbstractContainerScreen<?> containerScreen)) {
			return "{\"ok\":false,\"error\":\"No container screen is open\"}";
		}
		if (menuSlot < 0 || menuSlot >= containerScreen.getMenu().slots.size()) {
			return "{\"ok\":false,\"error\":\"Invalid menu slot\"}";
		}
		Slot slot = containerScreen.getMenu().slots.get(menuSlot);
		int x = containerScreen.getLeftPos() + slot.x + 8;
		int y = containerScreen.getTopPos() + slot.y + 8;
		VirtualInput.moveToSlot(containerScreen, menuSlot);
		return "{\"ok\":true,\"menuSlot\":" + menuSlot + ",\"x\":" + x + ",\"y\":" + y + "}";
	}

	private static String throwSlot(int menuSlot, boolean fullStack) {
		Minecraft minecraft = Minecraft.getInstance();
		if (!(minecraft.gui.screen() instanceof AbstractContainerScreen<?> containerScreen) || minecraft.player == null || minecraft.gameMode == null) {
			return "{\"ok\":false,\"error\":\"No container screen is open\"}";
		}
		if (menuSlot < 0 || menuSlot >= containerScreen.getMenu().slots.size()) {
			return "{\"ok\":false,\"error\":\"Invalid menu slot\"}";
		}
		minecraft.gameMode.handleContainerInput(containerScreen.getMenu().containerId, menuSlot, fullStack ? 1 : 0, ContainerInput.THROW, minecraft.player);
		return "{\"ok\":true,\"menuSlot\":" + menuSlot + ",\"fullStack\":" + fullStack + "}";
	}

	private static String moveMouse(String position, int x, int y) {
		Minecraft minecraft = Minecraft.getInstance();
		int targetX = x;
		int targetY = y;
		if (!position.isEmpty()) {
			int margin = 4;
			switch (position.toLowerCase(Locale.ROOT)) {
				case "top-left" -> {
					targetX = margin;
					targetY = margin;
				}
				case "top-right" -> {
					targetX = minecraft.getWindow().getGuiScaledWidth() - margin;
					targetY = margin;
				}
				case "bottom-left" -> {
					targetX = margin;
					targetY = minecraft.getWindow().getGuiScaledHeight() - margin;
				}
				case "bottom-right" -> {
					targetX = minecraft.getWindow().getGuiScaledWidth() - margin;
					targetY = minecraft.getWindow().getGuiScaledHeight() - margin;
				}
				default -> {
					return "{\"ok\":false,\"error\":\"Unknown mouse position\"}";
				}
			}
		}
		if (targetX < 0 || targetY < 0) {
			return "{\"ok\":false,\"error\":\"Missing mouse coordinates\"}";
		}
		VirtualInput.move(targetX, targetY);
		return "{\"ok\":true,\"x\":" + targetX + ",\"y\":" + targetY + "}";
	}

	private static String clickMouse(int x, int y, int button, boolean shift) {
		Minecraft minecraft = Minecraft.getInstance();
		if (minecraft.gui.screen() == null) {
			return "{\"ok\":false,\"error\":\"No screen is open\"}";
		}
		if (x < 0 || y < 0 || x >= minecraft.getWindow().getGuiScaledWidth() || y >= minecraft.getWindow().getGuiScaledHeight()) {
			return "{\"ok\":false,\"error\":\"Mouse coordinates are outside the screen\"}";
		}

		VirtualInput.click(minecraft.gui.screen(), x, y, button, shift ? InputConstants.MOD_SHIFT : 0);
		return "{\"ok\":true,\"x\":" + x + ",\"y\":" + y + ",\"button\":" + button + ",\"shift\":" + shift + "}";
	}

	private static boolean matchesCondition(String condition, String screenName) {
		Minecraft minecraft = Minecraft.getInstance();
		if ("worldLoaded".equals(condition)) {
			return minecraft.level != null && minecraft.player != null && hasClientLevelLoaded(minecraft);
		}
		if ("screen".equals(condition)) {
			Screen screen = minecraft.gui.screen();
			return screen != null && (screen.getClass().getName().equals(screenName) || screen.getClass().getSimpleName().equals(screenName));
		}
		if ("noScreen".equals(condition)) {
			return minecraft.gui.screen() == null;
		}
		return false;
	}

	private static String runCommand(ServerPlayer player, String command) {
		String normalizedCommand = command.startsWith("/") ? command.substring(1) : command;
		player.level().getServer().getCommands().performPrefixedCommand(player.createCommandSourceStack().withPermission(LevelBasedPermissionSet.GAMEMASTER),
				normalizedCommand);
		return "{\"ok\":true," + jsonProperty("command", normalizedCommand) + ",\"dispatched\":true}";
	}

	private static boolean textMatches(String actual, String expected, boolean contains) {
		if (contains) {
			return actual.toLowerCase(Locale.ROOT).contains(expected.toLowerCase(Locale.ROOT));
		}
		return actual.equals(expected);
	}

	private static int keyCode(String keyName) {
		return switch (keyName.toUpperCase(Locale.ROOT)) {
			case "ESC", "ESCAPE" -> InputConstants.KEY_ESCAPE;
			case "E" -> InputConstants.KEY_E;
			case "ENTER", "RETURN" -> InputConstants.KEY_RETURN;
			case "TAB" -> InputConstants.KEY_TAB;
			case "SPACE" -> InputConstants.KEY_SPACE;
			case "KP_0", "NUMPAD0" -> InputConstants.KEY_NUMPAD0;
			case "UP" -> InputConstants.KEY_UP;
			case "DOWN" -> InputConstants.KEY_DOWN;
			case "LEFT" -> InputConstants.KEY_LEFT;
			case "RIGHT" -> InputConstants.KEY_RIGHT;
			default -> keyName.length() == 1 && Character.toUpperCase(keyName.charAt(0)) >= 'A' && Character.toUpperCase(keyName.charAt(0)) <= 'Z'
					? InputConstants.KEY_A + Character.toUpperCase(keyName.charAt(0)) - 'A'
					: InputConstants.UNKNOWN.getValue();
		};
	}

	private static void sleep(long millis) {
		try {
			Thread.sleep(millis);
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
		}
	}
}
