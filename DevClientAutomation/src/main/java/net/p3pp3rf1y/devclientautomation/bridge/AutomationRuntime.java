package net.p3pp3rf1y.devclientautomation.bridge;

import net.minecraft.client.Minecraft;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

import java.time.Duration;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.Function;
import java.util.function.Supplier;

public final class AutomationRuntime {
	private static final Duration TASK_TIMEOUT = Duration.ofSeconds(10);

	private AutomationRuntime() {
	}

	public static <T> T runOnClient(Supplier<T> supplier) {
		return runOnClient(supplier, TASK_TIMEOUT);
	}

	public static <T> T runOnClient(Supplier<T> supplier, Duration timeout) {
		CompletableFuture<T> future = new CompletableFuture<>();
		Minecraft.getInstance().execute(() -> {
			try {
				future.complete(supplier.get());
			} catch (Throwable t) {
				future.completeExceptionally(t);
			}
		});
		return waitForTask(future, timeout, "client");
	}

	public static <T> T runOnServer(Function<ServerPlayer, T> function) {
		ServerTaskContext context = runOnClient(() -> {
			MinecraftServer server = Minecraft.getInstance().getSingleplayerServer();
			if (server == null) {
				throw new IllegalStateException("Singleplayer server is not loaded");
			}
			if (Minecraft.getInstance().player == null) {
				throw new IllegalStateException("Client player is not loaded");
			}
			return new ServerTaskContext(server, Minecraft.getInstance().player.getUUID());
		});

		CompletableFuture<T> future = new CompletableFuture<>();
		context.server().execute(() -> {
			try {
				ServerPlayer player = context.server().getPlayerList().getPlayer(context.playerUuid());
				if (player == null) {
					throw new IllegalStateException("Server player is not loaded");
				}
				future.complete(function.apply(player));
			} catch (Throwable t) {
				future.completeExceptionally(t);
			}
		});
		return waitForTask(future, TASK_TIMEOUT, "server");
	}

	static <T> T waitForTask(CompletableFuture<T> future, Duration timeout, String taskName) {
		if (timeout.isZero() || timeout.isNegative()) {
			throw new IllegalArgumentException(taskName + " task timeout must be positive");
		}
		try {
			return future.get(timeout.toMillis(), TimeUnit.MILLISECONDS);
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
			throw new IllegalStateException("Interrupted while waiting for " + taskName + " task", e);
		} catch (ExecutionException e) {
			throw new IllegalStateException("Failed to run " + taskName + " task: " + e.getCause(), e);
		} catch (TimeoutException e) {
			throw new IllegalStateException("Timed out waiting for " + taskName + " task after " + timeout.toMillis() + " ms", e);
		}
	}

	private record ServerTaskContext(MinecraftServer server, UUID playerUuid) {
	}
}
