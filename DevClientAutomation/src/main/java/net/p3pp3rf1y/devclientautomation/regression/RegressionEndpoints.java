package net.p3pp3rf1y.devclientautomation.regression;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import com.mojang.blaze3d.platform.InputConstants;
import com.sun.net.httpserver.HttpExchange;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.input.MouseButtonInfo;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Blocks;
import net.p3pp3rf1y.devclientautomation.DevClientAutomation;
import net.p3pp3rf1y.devclientautomation.bridge.AutomationRuntime;
import net.p3pp3rf1y.devclientautomation.bridge.EndpointRegistry;
import net.p3pp3rf1y.devclientautomation.bridge.HttpJson;
import net.p3pp3rf1y.devclientautomation.input.BackgroundInputPolicy;
import net.p3pp3rf1y.devclientautomation.input.VirtualInput;
import net.p3pp3rf1y.devclientautomation.input.VirtualInputState;
import net.p3pp3rf1y.devclientautomation.mixin.KeyMappingAccess;
import net.p3pp3rf1y.devclientautomation.mixin.MouseHandlerAccess;
import net.p3pp3rf1y.devclientautomation.regression.actions.RegressionActionMetadata;
import net.p3pp3rf1y.devclientautomation.regression.actions.RegressionPeer;

import java.io.IOException;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public final class RegressionEndpoints {
	private RegressionEndpoints() {
	}

	public static void register(EndpointRegistry endpoints) {
		endpoints.register("/regression/catalog", RegressionEndpoints::catalog);
		endpoints.register("/regression/run", RegressionEndpoints::run);
		endpoints.register("/regression/status", RegressionEndpoints::status);
		endpoints.register("/regression/cancel", RegressionEndpoints::cancel);
		endpoints.register("/regression/probe-background-attack", RegressionEndpoints::probeBackgroundAttack);
		RegressionPeer.register(endpoints);
	}

	private static void catalog(HttpExchange exchange) throws IOException {
		HttpJson.requireMethod(exchange, "GET");
		HttpJson.sendJsonHandling(exchange, DevClientAutomation.getLogger(),
				() -> catalogJson(RegressionCoordinator.get().actions(), RegressionCoordinator.get().suites()));
	}

	static Map<String, List<String>> suiteTests(Map<String, RegressionSuite> suites) {
		Map<String, List<String>> suiteTests = new LinkedHashMap<>();
		suites.forEach((id, suite) -> suiteTests.put(id, suite.tests().stream().map(RegressionTest::id).toList()));
		return Collections.unmodifiableMap(new LinkedHashMap<>(suiteTests));
	}

	static String catalogJson(Map<String, RegressionActionMetadata> actions, Map<String, RegressionSuite> suites) {
		Map<String, List<String>> suiteTests = suiteTests(suites);
		Map<String, Object> catalog = new LinkedHashMap<>();
		catalog.put("actions", actions);
		catalog.put("suites", suiteTests.keySet());
		catalog.put("suiteTests", suiteTests);
		Map<String, Object> requirements = new LinkedHashMap<>();
		suites.forEach((id, suite) -> {
			Map<String, Object> tests = new LinkedHashMap<>();
			suite.tests().forEach(test -> tests.put(test.id(), Map.of("effectiveRequirements", test.requires().stream().sorted().toList())));
			requirements.put(id, tests);
		});
		catalog.put("testMetadata", requirements);
		return HttpJson.toJson(catalog);
	}

	private static void run(HttpExchange exchange) throws IOException {
		HttpJson.requireMethod(exchange, "POST");
		HttpJson.sendJsonHandling(exchange, DevClientAutomation.getLogger(), () -> {
			JsonObject request;
			try {
				request = HttpJson.readObject(exchange);
			} catch (IOException e) {
				throw new IllegalStateException("Could not read regression request", e);
			}
			String suiteId = HttpJson.string(request, "suiteId", "");
			String testId = HttpJson.string(request, "testId", "");
			if (suiteId.isBlank() || testId.isBlank()) {
				throw new IllegalArgumentException("suiteId and testId are required");
			}
			return HttpJson.toJson(RegressionCoordinator.get().start(suiteId, testId, HttpJson.string(request, "conformanceFailureAction", ""),
					HttpJson.string(request, "actionFailureAfter", ""), HttpJson.bool(request, "cleanupFailure", false),
					HttpJson.string(request, "preparationToken", ""), reportContext(request, exchange), HttpJson.integer(request, "peerPort", 0)));
		});
	}

	private static void status(HttpExchange exchange) throws IOException {
		HttpJson.requireMethod(exchange, "GET");
		HttpJson.sendJsonHandling(exchange, DevClientAutomation.getLogger(), () -> statusJson(RegressionCoordinator.get().status()));
	}

	static String statusJson(RegressionResultModel.RunStatus status) {
		return HttpJson.toJson(status);
	}

	private static RegressionResultModel.ReportContext reportContext(JsonObject request, HttpExchange exchange) {
		RegressionResultModel.ReportContext supplied = request.has("reportContext")
				? new Gson().fromJson(request.get("reportContext"), RegressionResultModel.ReportContext.class)
				: RegressionResultModel.ReportContext.unknown();
		String rerun = supplied.rerunCommand().isEmpty() ? rerunCommand(request, exchange.getLocalAddress().getPort()) : supplied.rerunCommand();
		return new RegressionResultModel.ReportContext(new RegressionResultModel.RuntimeIdentity(DevClientAutomation.LOADER,
				DevClientAutomation.MINECRAFT_VERSION, ProcessHandle.current().pid(), supplied.runtimeIdentity().controller()), rerun, supplied.artifacts());
	}

	static String rerunCommand(JsonObject request, int port) {
		StringBuilder command = new StringBuilder("pwsh -NoProfile -File scripts/dev-client/regression.ps1 -Command run");
		appendRerunOption(command, request, "suiteId", "Suite");
		appendRerunOption(command, request, "testId", "Test");
		command.append(" -BaseUrl 'http://127.0.0.1:").append(port).append("'");
		int peerPort = HttpJson.integer(request, "peerPort", 0);
		if (peerPort > 0) {
			command.append(" -WithPeer -PeerBaseUrl 'http://127.0.0.1:").append(peerPort).append("'");
		}
		appendRerunOption(command, request, "conformanceFailureAction", "ConformanceFailureAction");
		appendRerunOption(command, request, "actionFailureAfter", "ActionFailureAfter");
		appendRerunOption(command, request, "preparationToken", "PreparationToken");
		if (HttpJson.bool(request, "cleanupFailure", false)) {
			command.append(" -CleanupFailure");
		}
		return command.toString();
	}

	private static void appendRerunOption(StringBuilder command, JsonObject request, String field, String option) {
		String value = HttpJson.string(request, field, "");
		if (!value.isEmpty()) {
			command.append(" -").append(option).append(" '").append(value.replace("'", "''")).append("'");
		}
	}

	private static void cancel(HttpExchange exchange) throws IOException {
		HttpJson.requireMethod(exchange, "POST");
		HttpJson.sendJsonHandling(exchange, DevClientAutomation.getLogger(), () -> HttpJson.toJson(RegressionCoordinator.get().cancel()));
	}

	private static void probeBackgroundAttack(HttpExchange exchange) throws IOException {
		HttpJson.requireMethod(exchange, "POST");
		HttpJson.sendJsonHandling(exchange, DevClientAutomation.getLogger(), () -> {
			if (!BackgroundInputPolicy.enabled()) {
				throw new IllegalStateException("Background attack probe requires a background regression client");
			}
			String mode;
			try {
				mode = HttpJson.string(HttpJson.readObject(exchange), "mode", "");
			} catch (IOException e) {
				throw new IllegalStateException("Could not read background attack probe request", e);
			}
			if (mode.equals("stones")) {
				return HttpJson.toJson(AutomationRuntime.runOnServer(player -> {
					int stones = 0;
					for (int x = 252; x <= 260; x++) {
						for (int z = 252; z <= 260; z++) {
							if (player.level().getBlockState(new BlockPos(x, 72, z)).is(Blocks.STONE)) {
								stones++;
							}
						}
					}
					return Map.of("stones", stones, "creative", player.isCreative(), "x", player.getX(), "y", player.getY(), "z", player.getZ(), "yaw",
							player.getYRot(), "pitch", player.getXRot());
				}));
			}
			return HttpJson.toJson(AutomationRuntime.runOnClient(() -> probeClientAttack(mode)));
		});
	}

	private static Map<String, Object> probeClientAttack(String mode) {
		Minecraft minecraft = Minecraft.getInstance();
		KeyMapping attack = minecraft.options.keyAttack;
		KeyMappingAccess rawAttack = (KeyMappingAccess) attack;
		if (minecraft.player == null) {
			throw new IllegalStateException("Probe requires a loaded player");
		}
		switch (mode) {
			case "native" -> {
				return probeMouseCallback(minecraft, attack, rawAttack);
			}
			case "armStart" -> {
				if (minecraft.gui.screen() == null) {
					throw new IllegalStateException("Queue the entry probe with a screen open so vanilla cannot consume it first");
				}
				int previousClicks = rawAttack.devClientAutomation$queuedClicks();
				boolean previousDown = rawAttack.devClientAutomation$rawDown();
				RegressionCoordinator.queueAttackForProbe(attack);
				try {
					RegressionCoordinator.get().start("linked-storage-action-conformance", "empty-crafting-times-out-with-slot-diagnostics", "");
				} catch (RuntimeException e) {
					attack.setDown(previousDown);
					rawAttack.devClientAutomation$setQueuedClicks(previousClicks);
					throw e;
				}
				return Map.of("mode", mode, "armed", rawAttack.devClientAutomation$rawDown() && rawAttack.devClientAutomation$queuedClicks() > previousClicks);
			}
			case "armCancel" -> {
				return Map.of("mode", mode, "armed", RegressionCoordinator.get().requestCancellationWithQueuedAttackProbe());
			}
			case "inspect" -> {
			}
			default -> throw new IllegalArgumentException("Unknown background attack probe mode " + mode);
		}
		return Map.of("mode", mode, "attackDown", rawAttack.devClientAutomation$rawDown(), "queuedClicks", rawAttack.devClientAutomation$queuedClicks(),
				"screen", minecraft.gui.screen() == null ? "none" : minecraft.gui.screen().getClass().getSimpleName());
	}

	private static Map<String, Object> probeMouseCallback(Minecraft minecraft, KeyMapping attack, KeyMappingAccess rawAttack) {
		int button = InputConstants.MOUSE_BUTTON_LEFT;
		if (minecraft.gui.screen() != null || minecraft.gui.overlay() != null || VirtualInputState.heldMouseButton() >= 0
				|| rawAttack.devClientAutomation$rawDown() || rawAttack.devClientAutomation$queuedClicks() != 0
				|| !attack.getKey().equals(InputConstants.Type.MOUSE.getOrCreate(button))) {
			throw new IllegalStateException("Native button probe requires an unobstructed world with a neutral, left-button attack mapping");
		}
		MouseHandlerAccess mouse = (MouseHandlerAccess) minecraft.mouseHandler;
		long window = minecraft.getWindow().handle();
		boolean nativeDown;
		int nativeClicks;
		try {
			mouse.pressVirtualButton(window, new MouseButtonInfo(button, 0), 1);
			nativeDown = rawAttack.devClientAutomation$rawDown();
			nativeClicks = rawAttack.devClientAutomation$queuedClicks();
		} finally {
			mouse.pressVirtualButton(window, new MouseButtonInfo(button, 0), 0);
			attack.setDown(false);
			rawAttack.devClientAutomation$setQueuedClicks(0);
		}
		boolean virtualDown;
		int virtualClicks;
		boolean virtualReleased;
		try {
			VirtualInput.pressMouseButton(button);
			virtualDown = rawAttack.devClientAutomation$rawDown();
			virtualClicks = rawAttack.devClientAutomation$queuedClicks();
			VirtualInput.releaseMouseButton();
			virtualReleased = !rawAttack.devClientAutomation$rawDown();
		} finally {
			VirtualInput.releaseMouseButton();
			attack.setDown(false);
			rawAttack.devClientAutomation$setQueuedClicks(0);
		}
		return Map.of("mode", "native", "attackDown", nativeDown, "queuedClicks", nativeClicks, "virtualAttackDown", virtualDown, "virtualQueuedClicks",
				virtualClicks, "virtualReleased", virtualReleased);
	}
}
