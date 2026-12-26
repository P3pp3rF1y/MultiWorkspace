package net.p3pp3rf1y.devclientautomation.regression.actions;

import com.google.gson.JsonObject;
import com.mojang.logging.LogUtils;
import io.netty.channel.ChannelFuture;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerConnectionListener;
import net.p3pp3rf1y.devclientautomation.input.BackgroundInputPolicy;
import net.p3pp3rf1y.devclientautomation.mixin.ServerConnectionListenerAccess;
import org.slf4j.Logger;

import javax.annotation.Nullable;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;

public final class PeerConnectAction extends TypedRegressionAction<Void> {
	private static final Logger LOGGER = LogUtils.getLogger();

	public PeerConnectAction() {
		super("peer.connect", "1", Set.of("minecraft:client"));
	}

	@Override
	protected Void parseArguments(JsonObject args, String description) {
		requireNoArguments(args, description);
		return null;
	}

	@Override
	protected RegressionActionExecution start(RegressionExecutionContext context, Void arguments) {
		if (context.peerPort() == 0) {
			throw RegressionActionFailure.infrastructure("This regression requires a background test guest (use -WithPeer)");
		}
		var server = context.minecraft().getSingleplayerServer();
		if (!BackgroundInputPolicy.enabled() || System.getProperty("devclientautomation.disposableRuntimeId") == null || server == null
				|| server.isPublished()) {
			throw RegressionActionFailure.infrastructure("Peer connection requires an unpublished, disposable background test world");
		}
		BlockPos support = context.support();
		BlockPos stand = context.standingPosition().south();
		var connection = server.getConnection();
		boolean pausedAtRequest = context.minecraft().isPaused();
		LOGGER.info("Regression host login: phase=request, paused={}", pausedAtRequest);
		var endpoint = context.onServerResult(player -> {
			LOGGER.info("Regression host login: phase=request, serverTick={}", server.getTickCount());
			ServerPlayer guest = server.getPlayerList().getPlayerByName(RegressionPeer.PLAYER_NAME);
			return guest == null ? openListener(connection) : new Endpoint(guestPort(guest), null);
		});
		context.registerClientRestoration("peerListener", () -> endpoint.thenAccept(address -> {
			ChannelFuture listener = address.listener();
			if (listener != null) {
				server.execute(() -> {
					if (((ServerConnectionListenerAccess) connection).getRegressionListenerChannels().remove(listener)) {
						listener.channel().close();
					}
				});
			}
		}));
		var connected = endpoint.thenCompose(address -> {
			JsonObject request = new JsonObject();
			request.addProperty("action", "connect");
			request.addProperty("runId", context.runId());
			request.addProperty("port", address.port());
			request.addProperty("support", support.asLong());
			return RegressionPeer.send(context.peerPort(), request);
		});
		return new TickRegressionActionExecution(context) {
			private CompletableFuture<Void> positioned;
			private boolean loggedResponse;

			@Override
			public RegressionActionProgress tick() {
				if (!connected.isDone()) {
					return RegressionActionProgress.WAITING;
				}
				if (!loggedResponse) {
					loggedResponse = true;
					String response = connected.isCompletedExceptionally() ? "error" : "completed";
					LOGGER.info("Regression host login: phase=response, result={}, paused={}", response, context.minecraft().isPaused());
					if (context.minecraft().getSingleplayerServer() == server) {
						server.execute(() -> LOGGER.info("Regression host login: phase=response, serverTick={}", server.getTickCount()));
					}
				}
				JsonObject result = connected.join();
				if (positioned == null) {
					RegressionActionProgress progress = RegressionPeer.readResult(result, this::fail, this::failAssertion);
					if (progress != RegressionActionProgress.PASSED) {
						return progress;
					}
					positioned = context.onServer(player -> {
						ServerPlayer guest = server.getPlayerList().getPlayerByName(RegressionPeer.PLAYER_NAME);
						if (guest == null || guest.serverLevel() != server.overworld() || guestPort(guest) != endpoint.join().port()) {
							throw RegressionActionFailure.infrastructure("The regression guest is not connected to this test world");
						}
						var position = guest.position();
						float yaw = guest.getYRot();
						float pitch = guest.getXRot();
						var level = guest.serverLevel();
						context.setPeerRestoration(() -> {
							if (server.getPlayerList().getPlayer(guest.getUUID()) == guest) {
								guest.closeContainer();
								if (!guest.teleportTo(level, position.x, position.y, position.z, Set.of(), yaw, pitch)) {
									throw RegressionActionFailure.infrastructure("Could not restore the guest position");
								}
							}
						});
						if (!guest.teleportTo(level, stand.getX() + 0.5, stand.getY(), stand.getZ() + 0.5, Set.of(), 0, 0)) {
							throw RegressionActionFailure.infrastructure("Connected peer could not be positioned in the test cell");
						}
					});
				}
				if (!positioned.isDone()) {
					return RegressionActionProgress.WAITING;
				}
				positioned.join();
				observe(Map.of("player", RegressionPeer.PLAYER_NAME), result.getAsJsonObject("expectedActual").get("actual"));
				return RegressionActionProgress.PASSED;
			}
		};
	}

	private static int guestPort(ServerPlayer guest) {
		if (guest.connection.connection.channel().localAddress() instanceof InetSocketAddress address && address.getAddress().isLoopbackAddress()) {
			return address.getPort();
		}
		throw RegressionActionFailure.infrastructure("The regression guest must be connected over loopback");
	}

	private record Endpoint(int port, @Nullable ChannelFuture listener) {
	}

	private static Endpoint openListener(ServerConnectionListener listener) {
		try {
			InetAddress address = InetAddress.getByName("127.0.0.1");
			// Capture only the channel appended by this bind, not the host's memory listener.
			var channels = ((ServerConnectionListenerAccess) listener).getRegressionListenerChannels();
			synchronized (channels) {
				int index = channels.size();
				listener.startTcpServerListener(address, 0);
				if (channels.size() == index + 1) {
					ChannelFuture bound = channels.get(index);
					if (bound.channel().localAddress() instanceof InetSocketAddress local && address.equals(local.getAddress())) {
						return new Endpoint(local.getPort(), bound);
					}
				}
				throw RegressionActionFailure.infrastructure("Could not identify the owned loopback test-world listener");
			}
		} catch (IOException e) {
			throw new IllegalStateException("Could not start the loopback test-world listener", e);
		}
	}

}
