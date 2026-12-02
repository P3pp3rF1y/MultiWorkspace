package net.p3pp3rf1y.devclientautomation.regression;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.client.Minecraft;
import net.p3pp3rf1y.devclientautomation.DevClientAutomation;

import javax.annotation.Nullable;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

public final class DisposableRuntime {
	public static final String CAPABILITY = DevClientAutomation.MOD_ID + ":disposableRuntime";
	private static final String DIRECTORY_PROPERTY = "devclientautomation.disposableRuntimeDirectory";
	private static final String ID_PROPERTY = "devclientautomation.disposableRuntimeId";
	private static final String WORLD_PROPERTY = "devclientautomation.disposableWorldName";
	private static final String MANIFEST = "dev-client-disposable-runtime.json";
	private static final String QUARANTINED = "dev-client-disposable-runtime.quarantined";

	private DisposableRuntime() {
	}

	public static boolean isActive() {
		return isActive(Minecraft.getInstance().gameDirectory.toPath());
	}

	public static boolean isConfiguredWorldName(String worldName) {
		return isAllowedWorldName(Minecraft.getInstance().gameDirectory.toPath(), worldName);
	}

	public static void quarantine() {
		try {
			Files.writeString(Minecraft.getInstance().gameDirectory.toPath().resolve(QUARANTINED), "quarantined\n", StandardCharsets.UTF_8);
		} catch (IOException e) {
			throw new IllegalStateException("Unable to quarantine disposable runtime", e);
		}
	}

	static boolean isActive(Path gameDirectory) {
		String expectedDirectory = System.getProperty(DIRECTORY_PROPERTY);
		String expectedId = System.getProperty(ID_PROPERTY);
		String expectedWorld = System.getProperty(WORLD_PROPERTY);
		if (blank(expectedDirectory) || blank(expectedId) || blank(expectedWorld)) {
			return false;
		}
		try {
			Path actual = gameDirectory.toRealPath();
			Path configured = Path.of(expectedDirectory).toRealPath();
			if (!actual.equals(configured) || Files.exists(actual.resolve(QUARANTINED))) {
				return false;
			}
			JsonObject manifest = JsonParser.parseString(Files.readString(actual.resolve(MANIFEST), StandardCharsets.UTF_8)).getAsJsonObject();
			if (!expectedId.equals(string(manifest, "id")) || !expectedWorld.equals(string(manifest, "worldName"))
					|| !"active".equals(string(manifest, "state"))) {
				return false;
			}
			Path manifestDirectory = Path.of(string(manifest, "path")).toRealPath();
			return actual.equals(manifestDirectory);
		} catch (IOException | RuntimeException e) {
			return false;
		}
	}

	static boolean isAllowedWorldName(Path gameDirectory, String worldName) {
		return worldName.equals(System.getProperty(WORLD_PROPERTY)) && isActive(gameDirectory);
	}

	private static String string(JsonObject object, String name) {
		if (!object.has(name) || !object.get(name).isJsonPrimitive() || !object.getAsJsonPrimitive(name).isString()) {
			throw new IllegalStateException("Disposable runtime manifest is missing string " + name);
		}
		return object.get(name).getAsString();
	}

	private static boolean blank(@Nullable String value) {
		return value == null || value.isBlank();
	}
}
