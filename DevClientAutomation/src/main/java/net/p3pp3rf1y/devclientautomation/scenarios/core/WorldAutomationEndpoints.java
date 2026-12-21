package net.p3pp3rf1y.devclientautomation.scenarios.core;

import com.google.gson.JsonObject;
import com.mojang.blaze3d.platform.InputConstants;
import com.sun.net.httpserver.HttpExchange;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.input.MouseButtonInfo;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderGetter;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.HolderSet;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Difficulty;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.LevelSettings;
import net.minecraft.world.level.WorldDataConfiguration;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.FlatLevelSource;
import net.minecraft.world.level.levelgen.WorldDimensions;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraft.world.level.levelgen.flat.FlatLayerInfo;
import net.minecraft.world.level.levelgen.flat.FlatLevelGeneratorSettings;
import net.minecraft.world.level.levelgen.placement.PlacedFeature;
import net.minecraft.world.level.levelgen.presets.WorldPresets;
import net.p3pp3rf1y.devclientautomation.bridge.AutomationRuntime;
import net.p3pp3rf1y.devclientautomation.bridge.EndpointRegistry;
import net.p3pp3rf1y.devclientautomation.regression.DisposableRuntime;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.TimeUnit;

import static net.p3pp3rf1y.devclientautomation.bridge.HttpJson.bool;
import static net.p3pp3rf1y.devclientautomation.bridge.HttpJson.integer;
import static net.p3pp3rf1y.devclientautomation.bridge.HttpJson.jsonProperty;
import static net.p3pp3rf1y.devclientautomation.bridge.HttpJson.longValue;
import static net.p3pp3rf1y.devclientautomation.bridge.HttpJson.readObject;
import static net.p3pp3rf1y.devclientautomation.bridge.HttpJson.requireMethod;
import static net.p3pp3rf1y.devclientautomation.bridge.HttpJson.sendJson;
import static net.p3pp3rf1y.devclientautomation.bridge.HttpJson.sendJsonHandling;
import static net.p3pp3rf1y.devclientautomation.bridge.HttpJson.string;

public final class WorldAutomationEndpoints {
	private static final Logger LOGGER = LoggerFactory.getLogger("devclientautomation");
	private static final String AUTOMATION_WORLD_NAME = "Dev Client Automation Void Platform";
	private static final int PLATFORM_Y = 72;
	private static final int PLATFORM_RADIUS = 15;

	private WorldAutomationEndpoints() {
	}

	public static void register(EndpointRegistry endpoints) {
		endpoints.register("/world/load", WorldAutomationEndpoints::loadWorld);
		endpoints.register("/world/wait-autosaves", WorldAutomationEndpoints::waitForAutosaves);
		endpoints.register("/world/survival", WorldAutomationEndpoints::setSurvivalMode);
		endpoints.register("/player/fill-inventory", WorldAutomationEndpoints::fillPlayerInventory);
	}

	private static void waitForAutosaves(HttpExchange exchange) throws IOException {
		requireMethod(exchange, "POST");
		JsonObject request = readObject(exchange);
		String worldName = string(request, "worldName", AUTOMATION_WORLD_NAME);
		int count = integer(request, "count", 2);
		long timeoutMs = longValue(request, "timeoutMs", 700_000L);
		long pollMs = longValue(request, "pollMs", 1_000L);
		sendJsonHandling(exchange, LOGGER, () -> autosaveWaitResultJson(waitForAutosaves(worldName, count, timeoutMs, pollMs)));
	}

	private static void setSurvivalMode(HttpExchange exchange) throws IOException {
		requireMethod(exchange, "POST");
		sendJsonHandling(exchange, LOGGER, () -> AutomationRuntime.runOnServer(WorldAutomationEndpoints::setSurvivalMode));
	}

	private static void fillPlayerInventory(HttpExchange exchange) throws IOException {
		requireMethod(exchange, "POST");
		sendJsonHandling(exchange, LOGGER, () -> AutomationRuntime.runOnServer(WorldAutomationEndpoints::fillPlayerInventory));
	}

	private static void loadWorld(HttpExchange exchange) throws IOException {
		requireMethod(exchange, "POST");
		JsonObject request = readObject(exchange);
		String worldName = string(request, "worldName", string(request, "buttonText", AUTOMATION_WORLD_NAME));
		if (!AUTOMATION_WORLD_NAME.equals(worldName) && !DisposableRuntime.isConfiguredWorldName(worldName)) {
			sendJson(exchange, "{\"ok\":false,\"error\":\"Only the automation world can be loaded\"}");
			return;
		}
		boolean autoConfirmExperimental = bool(request, "autoConfirmExperimental", true);
		long timeoutMs = longValue(request, "timeoutMs", 180_000L);
		sendJsonHandling(exchange, LOGGER, () -> loadWorld(worldName, autoConfirmExperimental, timeoutMs));
	}

	private static String loadWorld(String worldName, boolean autoConfirmExperimental, long timeoutMs) {
		if (timeoutMs <= 0L) {
			throw new IllegalArgumentException("timeoutMs must be positive");
		}
		String loadResult = AutomationRuntime.runOnClient(() -> loadOrCreateAutomationWorld(worldName), Duration.ofMillis(timeoutMs));
		if (!loadResult.contains("\"ok\":true")) {
			return loadResult;
		}

		long deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(timeoutMs);
		while (System.nanoTime() < deadline) {
			boolean loaded = AutomationRuntime.runOnClient(() -> {
				Minecraft minecraft = Minecraft.getInstance();
				return minecraft.level != null && minecraft.player != null && minecraft.hasSingleplayerServer()
						&& ClientControlEndpoints.hasClientLevelLoaded(minecraft);
			});
			if (loaded) {
				AutomationRuntime.runOnServer(WorldAutomationEndpoints::prepareAutomationPlatform);
				return "{\"ok\":true,\"worldLoaded\":true,\"created\":" + loadResult.contains("\"created\":true") + ",\"timedOut\":false}";
			}
			if (autoConfirmExperimental) {
				AutomationRuntime.runOnClient(WorldAutomationEndpoints::confirmExperimentalWarningIfPresent);
			}
			sleep(100);
		}
		return "{\"ok\":false,\"worldLoaded\":false,\"timedOut\":true}";
	}

	private static String loadOrCreateAutomationWorld(String worldName) {
		Minecraft minecraft = Minecraft.getInstance();
		if (minecraft.level != null && minecraft.player != null) {
			return "{\"ok\":false,\"error\":\"A world is already loaded; cannot verify the requested world\"}";
		}

		if (minecraft.getLevelSource().levelExists(worldName)) {
			minecraft.createWorldOpenFlows().openWorld(worldName, () -> {
			});
			return "{\"ok\":true,\"created\":false}";
		}

		LevelSettings levelSettings = new LevelSettings(worldName, GameType.CREATIVE, new LevelSettings.DifficultySettings(Difficulty.PEACEFUL, false, false),
				true, WorldDataConfiguration.DEFAULT);
		WorldOptions worldOptions = new WorldOptions(0L, false, false);
		minecraft.createWorldOpenFlows().createFreshLevel(worldName, levelSettings, worldOptions, WorldAutomationEndpoints::voidFlatDimensions, null);
		return "{\"ok\":true,\"created\":true}";
	}

	private static String setSurvivalMode(ServerPlayer player) {
		player.setGameMode(GameType.SURVIVAL);
		return "{\"ok\":true,\"gameMode\":\"survival\"}";
	}

	private static String fillPlayerInventory(ServerPlayer player) {
		int filled = 0;
		for (int slot = 1; slot < player.getInventory().getNonEquipmentItems().size(); slot++) {
			player.getInventory().getNonEquipmentItems().set(slot, new ItemStack(Items.STONE, 64));
			filled++;
		}
		player.getInventory().setChanged();
		return "{\"ok\":true,\"filled\":" + filled + "}";
	}

	private static String prepareAutomationPlatform(ServerPlayer player) {
		ServerLevel level = (ServerLevel) player.level();
		for (int x = -PLATFORM_RADIUS; x <= PLATFORM_RADIUS; x++) {
			for (int z = -PLATFORM_RADIUS; z <= PLATFORM_RADIUS; z++) {
				level.setBlock(new BlockPos(x, PLATFORM_Y, z), Blocks.STONE.defaultBlockState(), 3);
			}
		}
		if (!player.teleportTo(level, 0.5D, PLATFORM_Y + 1.0D, 0.5D, Set.of(), player.getYRot(), player.getXRot(), false)) {
			throw new IllegalStateException("Failed to position player on automation platform");
		}
		return "{\"ok\":true}";
	}

	private static AutosaveWaitResult waitForAutosaves(String worldName, int count, long timeoutMs, long pollMs) {
		Path logPath = getAutosaveLogPath();
		Path levelDatPath = getWorldLevelDatPath(worldName);
		int startingLogCount = countAutosaveMessages(logPath, worldName);
		FileTime previousLevelDatModified = getLastModifiedTime(levelDatPath);
		long deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(timeoutMs);
		int seen = 0;
		int seenLevelDatUpdates = 0;
		while (System.nanoTime() < deadline) {
			int seenLogMessages = Math.max(0, countAutosaveMessages(logPath, worldName) - startingLogCount);
			if (seenLogMessages >= count) {
				return new AutosaveWaitResult(true, false, count, seenLogMessages, "log", logPath.toString(), levelDatPath.toString());
			}

			FileTime currentLevelDatModified = getLastModifiedTime(levelDatPath);
			if (currentLevelDatModified != null && (previousLevelDatModified == null || currentLevelDatModified.compareTo(previousLevelDatModified) > 0)) {
				seenLevelDatUpdates++;
				previousLevelDatModified = currentLevelDatModified;
			}
			seen = Math.max(seenLogMessages, seenLevelDatUpdates);
			if (seen >= count) {
				return new AutosaveWaitResult(true, false, count, seen, "level.dat", logPath.toString(), levelDatPath.toString());
			}
			sleep(Math.max(100L, pollMs));
		}
		return new AutosaveWaitResult(false, true, count, seen, "timeout", logPath.toString(), levelDatPath.toString());
	}

	private static String autosaveWaitResultJson(AutosaveWaitResult result) {
		return "{\"ok\":" + result.ok() + ",\"timedOut\":" + result.timedOut() + ",\"requested\":" + result.requested() + ",\"seen\":" + result.seen() + ","
				+ jsonProperty("source", result.source()) + "," + jsonProperty("logPath", result.logPath()) + ","
				+ jsonProperty("levelDatPath", result.levelDatPath()) + "}";
	}

	private static Path getAutosaveLogPath() {
		Path logsPath = Minecraft.getInstance().gameDirectory.toPath().resolve("logs");
		Path debugLogPath = logsPath.resolve("debug.log");
		return Files.exists(debugLogPath) ? debugLogPath : logsPath.resolve("latest.log");
	}

	private static int countAutosaveMessages(Path logPath, String worldName) {
		if (!Files.exists(logPath)) {
			return 0;
		}
		String autosaveMarker = "Gathered mod list to write to world save " + worldName;
		try {
			return countOccurrences(Files.readString(logPath), autosaveMarker);
		} catch (IOException e) {
			throw new IllegalStateException("Failed to read autosave log " + logPath, e);
		}
	}

	private static Path getWorldLevelDatPath(String worldName) {
		return Minecraft.getInstance().gameDirectory.toPath().resolve("saves").resolve(worldName).resolve("level.dat");
	}

	private static FileTime getLastModifiedTime(Path path) {
		try {
			return Files.exists(path) ? Files.getLastModifiedTime(path) : null;
		} catch (IOException e) {
			throw new IllegalStateException("Failed to read last modified time for " + path, e);
		}
	}

	private static int countOccurrences(String text, String marker) {
		int count = 0;
		int offset = 0;
		while ((offset = text.indexOf(marker, offset)) >= 0) {
			count++;
			offset += marker.length();
		}
		return count;
	}

	private static WorldDimensions voidFlatDimensions(HolderLookup.Provider registryAccess) {
		HolderGetter<Biome> biomes = registryAccess.lookupOrThrow(Registries.BIOME);
		HolderGetter<PlacedFeature> placedFeatures = registryAccess.lookupOrThrow(Registries.PLACED_FEATURE);
		FlatLevelGeneratorSettings settings = new FlatLevelGeneratorSettings(Optional.of(HolderSet.direct(List.of())), biomes.getOrThrow(Biomes.THE_VOID),
				FlatLevelGeneratorSettings.createLakesList(placedFeatures));
		settings.setDecoration();
		settings.getLayersInfo().add(new FlatLayerInfo(1, Blocks.AIR));
		settings.updateLayers();
		return WorldPresets.createNormalWorldDimensions(registryAccess).replaceOverworldGenerator(registryAccess, new FlatLevelSource(settings));
	}

	private static boolean confirmExperimentalWarningIfPresent() {
		Screen screen = Minecraft.getInstance().gui.screen();
		if (screen == null || !screen.getClass().getSimpleName().equals("BackupConfirmScreen")) {
			return false;
		}
		for (GuiEventListener child : screen.children()) {
			if (child instanceof AbstractWidget widget && widget.isVisible() && widget.active
					&& widget.getMessage().getString().equals("I know what I'm doing!")) {
				double x = widget.getX() + widget.getWidth() / 2.0;
				double y = widget.getY() + widget.getHeight() / 2.0;
				MouseButtonEvent event = new MouseButtonEvent(x, y, new MouseButtonInfo(InputConstants.MOUSE_BUTTON_LEFT, 0));
				boolean clicked = screen.mouseClicked(event, false);
				screen.mouseReleased(event);
				return clicked;
			}
		}
		return false;
	}

	private static void sleep(long millis) {
		try {
			Thread.sleep(millis);
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
		}
	}

	private record AutosaveWaitResult(boolean ok, boolean timedOut, int requested, int seen, String source, String logPath, String levelDatPath) {
	}
}
