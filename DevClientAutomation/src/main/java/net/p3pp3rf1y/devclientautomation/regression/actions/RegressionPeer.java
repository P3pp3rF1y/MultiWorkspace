package net.p3pp3rf1y.devclientautomation.regression.actions;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.ConnectScreen;
import net.minecraft.client.gui.screens.DisconnectedScreen;
import net.minecraft.client.gui.screens.ReceivingLevelScreen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.multiplayer.resolver.ServerAddress;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.p3pp3rf1y.devclientautomation.bridge.HttpJson;
import net.p3pp3rf1y.devclientautomation.input.BackgroundInputPolicy;
import net.p3pp3rf1y.devclientautomation.mixin.ConnectScreenAccess;
import net.p3pp3rf1y.devclientautomation.mixin.DisconnectedScreenAccess;
import org.slf4j.Logger;

import javax.annotation.Nullable;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.ProxySelector;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.Function;

/** Bridges a single action at a time to an owned, loopback-only regression client. */
public final class RegressionPeer {
	static final String PLAYER_NAME = "RegressionGuest";
	private static final String PATH = "/regression/peer";
	private static final int TIMEOUT_SECONDS = 30;
	private static final Set<String> CONNECT_STATUSES = Set.of("connect.connecting", "connect.authorizing", "connect.encrypting", "connect.joining",
			"connect.negotiating");
	private static final Set<String> DISCONNECT_REASONS = Set.of("connect.aborted", "disconnect.endOfStream", "disconnect.genericReason",
			"disconnect.loginFailedInfo", "disconnect.loginFailedInfo.serversUnavailable", "disconnect.loginFailedInfo.invalidSession",
			"disconnect.loginFailedInfo.insufficientPrivileges", "disconnect.loginFailedInfo.userBanned", "disconnect.unknownHost", "disconnect.timeout",
			"multiplayer.disconnect.slow_login", "multiplayer.disconnect.unverified_username", "multiplayer.disconnect.authservers_down");
	private static final Map<String, RegressionAction> ACTIONS = Map.of("player.useTargetBlock", new UseTargetBlockAction(), "await.menu",
			new AwaitMenuAction(), "menu.openUpgradeTab", new OpenUpgradeTabAction(), "assert.upgradeSlot", new AssertUpgradeSlotAction());
	private static final RegressionPeer INSTANCE = new RegressionPeer();

	@Nullable
	private Pending pending;
	@Nullable
	private RegressionExecutionContext context;

	private RegressionPeer() {
	}

	public static void register(HttpServer server, Logger logger) {
		if (Boolean.getBoolean("devclientautomation.regressionPeer") && BackgroundInputPolicy.enabled()) {
			server.createContext(PATH, exchange -> INSTANCE.handle(exchange, logger));
		}
	}

	/** Driven by the already registered Forge client end-tick, on the same thread as request submission. */
	public static void tickClient() {
		INSTANCE.tick();
	}

	static RegressionActionInvocation bind(String actionId, JsonObject args, String description) {
		RegressionAction action = ACTIONS.get(actionId);
		if (action == null) {
			throw new IllegalArgumentException("Unsupported peer action " + actionId + " on " + description);
		}
		if (actionId.equals("await.menu") && !HttpJson.string(args, "kind", "backpackBlock").equals("backpackBlock")) {
			throw new IllegalArgumentException("Peer menu must be a placed backpack on " + description);
		}
		return action.bind(args, description);
	}

	static CompletableFuture<JsonObject> send(int port, JsonObject body) {
		if (port < 1 || port > 65535) {
			throw RegressionActionFailure.infrastructure("This regression requires a background test guest (use -WithPeer)");
		}
		HttpRequest request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + PATH)).timeout(Duration.ofSeconds(TIMEOUT_SECONDS + 2))
				.header("Content-Type", "application/json").POST(HttpRequest.BodyPublishers.ofString(body.toString())).build();
		return ClientHolder.HTTP.sendAsync(request, HttpResponse.BodyHandlers.ofString()).thenApply(response -> {
			if (response.statusCode() != 200) {
				throw RegressionActionFailure.infrastructure("Peer bridge returned HTTP " + response.statusCode());
			}
			return JsonParser.parseString(response.body()).getAsJsonObject();
		});
	}

	private void handle(HttpExchange exchange, Logger logger) throws IOException {
		if (exchange.getRequestMethod().equals("GET")) {
			HttpJson.sendJson(exchange, HttpJson.toJson(Map.of("processId", ProcessHandle.current().pid())));
			return;
		}
		HttpJson.requireMethod(exchange, "POST");
		JsonObject request = HttpJson.readObject(exchange);
		HttpJson.sendJsonHandling(exchange, logger, () -> submit(request, logger).join());
	}

	private CompletableFuture<String> submit(JsonObject request, Logger logger) {
		CompletableFuture<String> result = new CompletableFuture<>();
		ConnectionObservation observation = new ConnectionObservation();
		if ("connect".equals(HttpJson.string(request, "action", ""))) {
			result.whenComplete((response, failure) -> {
				ConnectionScreenState state = observation.state;
				logger.info("Regression guest login: result={}, readiness={}, status={}, disconnect={}",
						failure instanceof TimeoutException ? "deadline" : failure != null ? "error" : "completed", state.readiness(), state.status(),
						state.disconnect());
			});
		}
		Minecraft.getInstance().execute(() -> {
			if (result.isDone()) {
				return;
			}
			try {
				if (pending != null && !pending.result().isDone()) {
					throw new IllegalStateException("A peer action is already running");
				}
				pending = new Pending(start(request, observation), result);
			} catch (RuntimeException e) {
				result.completeExceptionally(e);
			}
		});
		return result.orTimeout(TIMEOUT_SECONDS, TimeUnit.SECONDS);
	}

	private RegressionActionExecution start(JsonObject request, ConnectionObservation observation) {
		String action = HttpJson.string(request, "action", "");
		String runId = HttpJson.string(request, "runId", "");
		if (action.equals("connect")) {
			return connect(runId, HttpJson.integer(request, "port", 0), BlockPos.of(HttpJson.longValue(request, "support", 0)), observation);
		}
		if (context == null || !connected() || !context.runId().equals(runId)) {
			throw new IllegalStateException("Peer is not ready for this regression case");
		}
		if (!action.equals("player.useTargetBlock") && !action.equals("await.menu") && !context.isExpectedMenu("backpackBlock", null)) {
			throw new IllegalStateException("Peer is not viewing the expected placed backpack");
		}
		return bind(action, request.getAsJsonObject("args"), "peer request").start(context);
	}

	private RegressionActionExecution connect(String runId, int port, BlockPos support, ConnectionObservation observation) {
		Minecraft minecraft = Minecraft.getInstance();
		if (runId.isBlank() || port < 1 || port > 65535 || minecraft.getSingleplayerServer() != null || !minecraft.getUser().getName().equals(PLAYER_NAME)) {
			throw new IllegalStateException("Peer must be a regression guest with a valid loopback port");
		}
		boolean reused = minecraft.level != null;
		if (reused && (context == null || minecraft.getConnection() == null
				|| !(minecraft.getConnection().getConnection().getRemoteAddress() instanceof InetSocketAddress address)
				|| !address.getAddress().isLoopbackAddress() || address.getPort() != port)) {
			throw new IllegalStateException("Peer is already connected to a different world");
		}

		RegressionExecutionContext guest = new RegressionExecutionContext(runId, new LinkedHashMap<>());
		guest.markPeerClient();
		guest.setSupport(support);
		context = guest;
		return new TickRegressionActionExecution(guest) {
			private boolean started = reused;

			@Override
			public RegressionActionProgress tick() {
				if (!started) {
					// The unloaded guest bridge can answer while Forge is still finishing its startup reload.
					if (minecraft.getOverlay() != null) {
						observation.record("startupOverlay", null, null);
						return RegressionActionProgress.WAITING;
					}
					String address = "127.0.0.1:" + port;
					ConnectScreen.startConnecting(new TitleScreen(), minecraft, ServerAddress.parseString(address),
							new ServerData("Regression host", address, true), false);
					started = true;
				}
				if (minecraft.screen instanceof ConnectScreen screen) {
					String status = safeConnectStatus(((ConnectScreenAccess) screen).getRegressionConnectStatus());
					observation.record("connecting", status, null);
					return RegressionActionProgress.WAITING;
				}
				if (minecraft.screen instanceof DisconnectedScreen screen) {
					observation.record("disconnected", null, safeDisconnectReason(((DisconnectedScreenAccess) screen).getRegressionDisconnectReason()));
					return fail("Guest could not join the loopback test world; see the guest client log");
				}
				if (minecraft.screen instanceof ReceivingLevelScreen) {
					observation.record("receivingLevel", null, null);
					return RegressionActionProgress.WAITING;
				}
				boolean playConnected = connected();
				if (!playConnected || minecraft.screen != null || minecraft.getOverlay() != null) {
					observation.record(!playConnected ? "waitingForPlay" : minecraft.screen != null ? "waitingForScreen" : "playOverlay", null, null);
					return RegressionActionProgress.WAITING;
				}
				observation.record("ready", null, null);
				observe(Map.of("player", PLAYER_NAME), Map.of("player", minecraft.player.getName().getString(), "connection", reused ? "reused" : "joined"));
				return RegressionActionProgress.PASSED;
			}
		};
	}

	static String safeConnectStatus(Component status) {
		return safeTranslation(status, CONNECT_STATUSES, false);
	}

	static String safeDisconnectReason(Component reason) {
		return safeTranslation(reason, DISCONNECT_REASONS, true);
	}

	private static String safeTranslation(Component component, Set<String> allowed, boolean includeNested) {
		if (!(component.getContents() instanceof TranslatableContents contents) || !allowed.contains(contents.getKey())) {
			return "unclassified";
		}
		// Never render the component or log string arguments, including in otherwise stock messages.
		if (includeNested && contents.getArgs().length > 0 && contents.getArgs()[0] instanceof Component nested
				&& nested.getContents() instanceof TranslatableContents detail && allowed.contains(detail.getKey())) {
			return contents.getKey() + ":" + detail.getKey();
		}
		return contents.getKey();
	}

	private static boolean connected() {
		Minecraft minecraft = Minecraft.getInstance();
		var connection = minecraft.getConnection();
		return minecraft.level != null && minecraft.player != null && !minecraft.player.isDeadOrDying() && minecraft.gameMode != null && connection != null
				&& connection.isAcceptingMessages();
	}

	private void tick() {
		Pending current = pending;
		if (current == null) {
			return;
		}
		if (!current.result().isDone()) {
			try {
				RegressionActionProgress progress = current.execution().tick();
				if (progress == RegressionActionProgress.WAITING) {
					return;
				}
				current.result().complete(HttpJson.toJson(Map.of("progress", progress.name(), "message", current.execution().failure(), "kind",
						current.execution().failureKind().name(), "expectedActual", current.execution().expectedActual())));
			} catch (RuntimeException e) {
				current.result().completeExceptionally(e);
			}
		}
		pending = null;
	}

	static RegressionActionProgress readResult(JsonObject result, Function<String, RegressionActionProgress> infrastructure,
			Function<String, RegressionActionProgress> assertion) {
		if (HttpJson.string(result, "progress", "").equals(RegressionActionProgress.PASSED.name())) {
			return RegressionActionProgress.PASSED;
		}
		String message = HttpJson.string(result, "message", HttpJson.string(result, "error", "Peer action did not return a result"));
		return HttpJson.string(result, "kind", "").equals(RegressionActionFailure.Kind.ASSERTION.name())
				? assertion.apply(message)
				: infrastructure.apply(message);
	}

	private record Pending(RegressionActionExecution execution, CompletableFuture<String> result) {
	}

	private static final class ConnectionObservation {
		private volatile ConnectionScreenState state = new ConnectionScreenState("notTicked", "notObserved", "none");

		private void record(String readiness, @Nullable String status, @Nullable String disconnect) {
			ConnectionScreenState previous = state;
			String nextStatus = status == null ? previous.status() : status;
			String nextDisconnect = disconnect == null ? previous.disconnect() : disconnect;
			if (!readiness.equals(previous.readiness()) || !nextStatus.equals(previous.status()) || !nextDisconnect.equals(previous.disconnect())) {
				state = new ConnectionScreenState(readiness, nextStatus, nextDisconnect);
			}
		}
	}

	private record ConnectionScreenState(String readiness, String status, String disconnect) {
	}

	private static final class ClientHolder {
		private static final HttpClient HTTP = HttpClient.newBuilder().proxy(ProxySelector.of(null)).connectTimeout(Duration.ofSeconds(5)).build();
	}
}
