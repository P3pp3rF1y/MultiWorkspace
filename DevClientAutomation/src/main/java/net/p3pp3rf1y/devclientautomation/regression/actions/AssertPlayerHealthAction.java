package net.p3pp3rf1y.devclientautomation.regression.actions;

import com.google.gson.JsonObject;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;

import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

/** Asserts that the player remains alive with at least the requested health. */
public final class AssertPlayerHealthAction extends TypedRegressionAction<Integer> {
	public AssertPlayerHealthAction() {
		super("assert.playerHealth", "1", Set.of("minecraft:client"));
	}

	@Override
	protected Integer parseArguments(JsonObject args, String description) {
		requireOnly(args, Set.of("minimum"), description);
		return optionalPositiveInt(args, "minimum", 1, description);
	}

	@Override
	protected RegressionActionExecution start(RegressionExecutionContext context, Integer minimum) {
		return new TickRegressionActionExecution(context) {
			private final int deadline = context.coordinatorTicks() + 100;
			private final LocalPlayer boundPlayer = context.minecraft().player;
			private final ClientLevel boundWorld = context.minecraft().level;
			private final MinecraftServer boundServer = context.minecraft().getSingleplayerServer();
			private final UUID playerId = boundPlayer == null ? null : boundPlayer.getUUID();
			private final ResourceKey<Level> dimension = boundWorld == null ? null : boundWorld.dimension();
			private ServerPlayer boundServerPlayer;
			private ServerLevel boundServerWorld;
			private CompletableFuture<ServerHealth> pending;
			private boolean interruptedPair;
			private RegressionActionProgress terminal;
			private String lastMismatch = "no paired observations";

			@Override
			public RegressionActionProgress tick() {
				if (terminal != null) {
					return terminal;
				}
				RegressionActionProgress progress = observePair();
				if (progress != RegressionActionProgress.WAITING) {
					pending = null;
					terminal = progress;
				}
				return progress;
			}

			private RegressionActionProgress observePair() {
				if (boundServer == null || boundPlayer == null) {
					return fail(RegressionActionFailure.Kind.INFRASTRUCTURE, "Integrated server or client player is unavailable");
				}
				boolean expired = context.coordinatorTicks() >= deadline;
				LocalPlayer clientPlayer = context.minecraft().player;
				String invalidClient = invalidClient(clientPlayer);
				if (pending == null) {
					if (expired || invalidClient != null) {
						return waitForPair(expired, invalidClient == null ? lastMismatch : invalidClient);
					}
					interruptedPair = false;
					pending = context.onServerResult(ServerHealth::read);
				}
				interruptedPair |= invalidClient != null;
				RegressionActionProgress progress = await(pending);
				if (progress == RegressionActionProgress.WAITING) {
					return expired ? waitForPair(true, "server health sample is pending; " + lastMismatch) : RegressionActionProgress.WAITING;
				}
				if (progress == RegressionActionProgress.FAILED) {
					return progress;
				}
				ServerHealth server = pending.join();
				pending = null; // Each result belongs to this client read only.
				if (!server.id().equals(playerId) || server.server() != boundServer || !server.dimension().equals(dimension)
						|| (boundServerPlayer != null && (server.player() != boundServerPlayer || server.world() != boundServerWorld))) {
					return waitForPair(expired, "Server player or world changed while synchronizing health");
				}
				if (server.dead() || server.health() < minimum) {
					observe(Map.of("minimum", minimum), Map.of("health", server.health()));
					return failAssertion("Server player is not alive with required health: minimum " + minimum + ", health " + server.health()
							+ ", deadOrDying " + server.dead());
				}
				boundServerPlayer = server.player();
				boundServerWorld = server.world();
				if (interruptedPair) {
					return waitForPair(expired, invalidClient == null ? "Client context was interrupted while sampling server health" : invalidClient);
				}
				if (expired) {
					return waitForPair(true, lastMismatch);
				}
				// This is a bounded cross-thread observation, not an atomic snapshot.
				float actual = clientPlayer.getHealth();
				boolean dead = clientPlayer.isDeadOrDying();
				observe(Map.of("minimum", minimum, "serverHealth", server.health()), Map.of("health", actual));
				if (!dead && actual >= minimum && Math.abs(actual - server.health()) < 0.01F) {
					return RegressionActionProgress.PASSED;
				}
				return waitForPair(false, "expected " + server.health() + ", actual " + actual + ", deadOrDying " + dead);
			}

			private String invalidClient(LocalPlayer clientPlayer) {
				if (clientPlayer == null) {
					return "Client player is unavailable while synchronizing server health";
				}
				if (!clientPlayer.getUUID().equals(playerId)) {
					return "Client player is stale while synchronizing server health: expected " + playerId + ", actual " + clientPlayer.getUUID();
				}
				if (clientPlayer != boundPlayer || boundWorld == null || context.minecraft().level != boundWorld || clientPlayer.level() != boundWorld
						|| context.minecraft().getSingleplayerServer() != boundServer) {
					return "Client player or world changed while synchronizing health";
				}
				return null;
			}

			private RegressionActionProgress waitForPair(boolean expired, String mismatch) {
				if (expired) {
					return failAssertion("Client player health did not synchronize: " + mismatch);
				}
				lastMismatch = mismatch;
				return RegressionActionProgress.WAITING;
			}
		};
	}

	private record ServerHealth(ServerPlayer player, ServerLevel world, MinecraftServer server, ResourceKey<Level> dimension, UUID id, float health,
			boolean dead) {
		private static ServerHealth read(ServerPlayer player) {
			ServerLevel world = player.level();
			return new ServerHealth(player, world, world.getServer(), world.dimension(), player.getUUID(), player.getHealth(), player.isDeadOrDying());
		}
	}
}
