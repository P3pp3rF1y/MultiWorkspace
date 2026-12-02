package net.p3pp3rf1y.devclientautomation.regression;

import com.google.gson.JsonObject;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;

import javax.annotation.Nullable;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

class DisposableRuntimeTest {
	private static final String DIRECTORY = "devclientautomation.disposableRuntimeDirectory";
	private static final String ID = "devclientautomation.disposableRuntimeId";
	private static final String WORLD = "devclientautomation.disposableWorldName";

	@TempDir
	Path temporary;

	@ParameterizedTest(name = "{0}")
	@MethodSource("runtimeIdentities")
	void isActiveRequiresMatchingIdAndWorld(IdentityParams params) throws IOException {
		Path runtime = Files.createDirectory(temporary.resolve("runtime")).toRealPath();
		writeManifest(runtime, "nonce", "unique-world", "active", runtime);

		withProperties(runtime, params.id(), params.world(), () -> {
			boolean active = DisposableRuntime.isActive(runtime);

			assertEquals(params.expectedActive(), active);
		});
	}

	@ParameterizedTest(name = "{0} allowed={1}")
	@CsvSource({"unique-world,true", "different-world,false", "Dev Client Automation Void Platform,false"})
	void isAllowedWorldNameAcceptsOnlyExactConfiguredWorld(String worldName, boolean expectedAllowed) throws IOException {
		Path runtime = Files.createDirectory(temporary.resolve("runtime")).toRealPath();
		writeManifest(runtime, "nonce", "unique-world", "active", runtime);

		withProperties(runtime, "nonce", "unique-world", () -> {
			boolean allowed = DisposableRuntime.isAllowedWorldName(runtime, worldName);

			assertEquals(expectedAllowed, allowed);
		});
	}

	@Test
	void isAllowedWorldNameRejectsRuntimeWithMismatchedId() throws IOException {
		Path runtime = Files.createDirectory(temporary.resolve("runtime")).toRealPath();
		writeManifest(runtime, "nonce", "unique-world", "active", runtime);

		withProperties(runtime, "other", "unique-world", () -> {
			boolean allowed = DisposableRuntime.isAllowedWorldName(runtime, "unique-world");

			assertFalse(allowed);
		});
	}

	@Test
	void isActiveRejectsMismatchedManifestPath() throws IOException {
		Path runtime = Files.createDirectory(temporary.resolve("runtime")).toRealPath();
		Path other = Files.createDirectory(temporary.resolve("other")).toRealPath();
		writeManifest(runtime, "nonce", "unique-world", "active", other);

		withProperties(runtime, "nonce", "unique-world", () -> {
			boolean active = DisposableRuntime.isActive(runtime);

			assertFalse(active);
		});
	}

	@Test
	void isActiveRejectsQuarantinedRuntime() throws IOException {
		Path runtime = Files.createDirectory(temporary.resolve("runtime")).toRealPath();
		writeManifest(runtime, "nonce", "unique-world", "active", runtime);
		Files.writeString(runtime.resolve("dev-client-disposable-runtime.quarantined"), "quarantined\n", StandardCharsets.UTF_8);

		withProperties(runtime, "nonce", "unique-world", () -> {
			boolean active = DisposableRuntime.isActive(runtime);
			boolean allowed = DisposableRuntime.isAllowedWorldName(runtime, "unique-world");

			assertFalse(active);
			assertFalse(allowed);
		});
	}

	private static Stream<IdentityParams> runtimeIdentities() {
		return Stream.of(new IdentityParams("nonce", "unique-world", true), new IdentityParams("other", "unique-world", false),
				new IdentityParams("nonce", "other-world", false));
	}

	private static void writeManifest(Path runtime, String id, String world, String state, Path manifestPath) throws IOException {
		JsonObject manifest = new JsonObject();
		manifest.addProperty("id", id);
		manifest.addProperty("path", manifestPath.toString());
		manifest.addProperty("worldName", world);
		manifest.addProperty("state", state);
		Files.writeString(runtime.resolve("dev-client-disposable-runtime.json"), manifest.toString(), StandardCharsets.UTF_8);
	}

	private static void withProperties(Path directory, String id, String world, Runnable assertion) {
		String oldDirectory = System.getProperty(DIRECTORY);
		String oldId = System.getProperty(ID);
		String oldWorld = System.getProperty(WORLD);
		try {
			System.setProperty(DIRECTORY, directory.toString());
			System.setProperty(ID, id);
			System.setProperty(WORLD, world);
			assertion.run();
		} finally {
			restore(DIRECTORY, oldDirectory);
			restore(ID, oldId);
			restore(WORLD, oldWorld);
		}
	}

	private static void restore(String key, @Nullable String value) {
		if (value == null) {
			System.clearProperty(key);
		} else {
			System.setProperty(key, value);
		}
	}

	private record IdentityParams(String id, String world, boolean expectedActive) {
	}
}
