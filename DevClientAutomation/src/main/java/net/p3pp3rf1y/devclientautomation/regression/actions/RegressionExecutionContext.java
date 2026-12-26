package net.p3pp3rf1y.devclientautomation.regression.actions;

import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.p3pp3rf1y.sophisticatedbackpacks.client.gui.BackpackScreen;
import net.p3pp3rf1y.sophisticatedbackpacks.common.gui.BackpackContainer;
import net.p3pp3rf1y.sophisticatedbackpacks.common.gui.BackpackContext;
import net.p3pp3rf1y.sophisticatedstorage.client.gui.StorageScreen;
import net.p3pp3rf1y.sophisticatedstorage.client.gui.TankScreen;
import net.p3pp3rf1y.sophisticatedstorage.common.gui.MovingTankContainerMenu;
import net.p3pp3rf1y.sophisticatedstorage.common.gui.StorageContainerMenu;
import net.p3pp3rf1y.sophisticatedstorage.common.gui.TankContainerMenu;
import net.p3pp3rf1y.sophisticatedstorageinmotion.client.gui.MovingStorageScreen;
import net.p3pp3rf1y.sophisticatedstorageinmotion.common.gui.MovingStorageContainerMenu;

import javax.annotation.Nullable;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;
import java.util.function.Function;

public final class RegressionExecutionContext {
	private final String runId;
	private final Map<String, Object> diagnostics;
	private final RegressionValueStore values = new RegressionValueStore();
	private final Map<String, Runnable> clientRestorations = new LinkedHashMap<>();

	/** Register before changing client state so failure and cancellation restore it too. */
	public void registerClientRestoration(String key, Runnable restoration) {
		clientRestorations.putIfAbsent(key, restoration);
	}

	public void cleanupClientState() {
		RuntimeException failure = null;
		for (Runnable restoration : clientRestorations.values()) {
			try {
				restoration.run();
			} catch (RuntimeException e) {
				if (failure == null) {
					failure = e;
				} else {
					failure.addSuppressed(e);
				}
			}
		}
		clientRestorations.clear();
		if (failure != null) {
			throw failure;
		}
	}
	private BlockPos support;
	private RegressionMutationJournal journal;
	private PlayerStatePolicy playerState = PlayerStatePolicy.ISOLATED;
	private String checkpoint = "";
	private boolean successful;
	private HeldBackpackJukeboxSoundObserver heldBackpackJukeboxSoundObserver;
	private int coordinatorTicks;
	private int peerPort;
	private boolean peerClient;
	@Nullable
	private Runnable peerRestoration;

	public RegressionExecutionContext(String runId, Map<String, Object> diagnostics) {
		this.runId = runId;
		this.diagnostics = diagnostics;
	}

	public void setPeerPort(int peerPort) {
		this.peerPort = peerPort;
	}

	int peerPort() {
		return peerPort;
	}

	void markPeerClient() {
		peerClient = true;
	}

	boolean isPeerClient() {
		return peerClient;
	}

	void setPeerRestoration(Runnable restore) {
		// If a case prepares the guest again, retain its pre-case position.
		if (peerRestoration == null) {
			peerRestoration = restore;
		}
	}

	public String runId() {
		return runId;
	}
	public void configurePlayerState(PlayerStatePolicy state, String checkpointId) {
		playerState = state;
		checkpoint = checkpointId;
	}
	public void markSuccessful() {
		successful = true;
	}
	public RegressionValueStore values() {
		return values;
	}
	public void prepareJournal(ServerPlayer player) {
		journal = RegressionMutationJournal.open(player, runId, playerState, checkpoint, diagnostics);
	}
	public RegressionMutationJournal journal() {
		if (journal == null) {
			throw new IllegalStateException("World mutation journal has not been prepared");
		}
		return journal;
	}
	public void cleanupJournal(ServerPlayer player) {
		try {
			if (peerRestoration != null) {
				peerRestoration.run();
				peerRestoration = null;
			}
		} finally {
			if (journal != null) {
				journal.finish(player, support, successful);
				journal = null;
			}
		}
	}
	public Minecraft minecraft() {
		return Minecraft.getInstance();
	}
	public void advanceCoordinatorTick() {
		coordinatorTicks++;
	}
	public int coordinatorTicks() {
		return coordinatorTicks;
	}
	public void observeHeldBackpackJukeboxSound(ResourceLocation sound) {
		clearHeldBackpackJukeboxSoundObserver();
		heldBackpackJukeboxSoundObserver = new HeldBackpackJukeboxSoundObserver(minecraft().getSoundManager(), sound);
	}
	public HeldBackpackJukeboxSoundObserver heldBackpackJukeboxSoundObserver() {
		if (heldBackpackJukeboxSoundObserver == null) {
			throw new IllegalStateException("Held backpack jukebox sound observer is not installed");
		}
		return heldBackpackJukeboxSoundObserver;
	}
	public void clearHeldBackpackJukeboxSoundObserver() {
		if (heldBackpackJukeboxSoundObserver != null) {
			heldBackpackJukeboxSoundObserver.remove();
			heldBackpackJukeboxSoundObserver = null;
		}
	}
	public CompletableFuture<Void> onServer(Consumer<ServerPlayer> task) {
		return onServerResult(player -> {
			task.accept(player);
			return null;
		});
	}
	public <T> CompletableFuture<T> onServerResult(Function<ServerPlayer, T> task) {
		Minecraft minecraft = minecraft();
		MinecraftServer server = minecraft.getSingleplayerServer();
		if (server == null || minecraft.player == null) {
			return CompletableFuture.failedFuture(new IllegalStateException("Integrated server or client player is unavailable"));
		}
		UUID playerId = minecraft.player.getUUID();
		CompletableFuture<T> result = new CompletableFuture<>();
		server.execute(() -> {
			try {
				ServerPlayer player = server.getPlayerList().getPlayer(playerId);
				if (player == null) {
					throw new IllegalStateException("Server player is unavailable");
				}
				result.complete(task.apply(player));
			} catch (Throwable error) {
				result.completeExceptionally(error);
			}
		});
		return result;
	}
	public void setSupport(BlockPos value) {
		support = value;
		putDiagnostic("supportPosition", position(value));
		diagnostics.put("supportPositionLong", value.asLong());
		putDiagnostic("standingPosition", position(standingPosition()));
		putDiagnostic("targetPosition", position(target()));
		putDiagnostic("supportSize", "9x9");
	}
	public BlockPos support() {
		if (support == null) {
			throw new IllegalStateException("Support platform has not been prepared");
		}
		return support;
	}
	public BlockPos standingPosition() {
		return support().above();
	}
	public BlockPos target() {
		return standingPosition().east(2);
	}

	private static Map<String, Integer> position(BlockPos position) {
		return Map.of("x", position.getX(), "y", position.getY(), "z", position.getZ());
	}

	public void putDiagnostic(String name, Object value) {
		diagnostics.put(name, value);
	}
	public Object getDiagnostic(String name) {
		return diagnostics.get(name);
	}

	public static void requireMenuKind(String kind, String description) {
		if (!Set.of("backpackBlock", "backpackItem", "storageBlock", "moving").contains(kind)) {
			throw new IllegalArgumentException("Argument kind on " + description + " must be backpackBlock, backpackItem, storageBlock, or moving");
		}
	}

	public boolean isExpectedMenu(String kind) {
		Minecraft minecraft = minecraft();
		if (minecraft.player == null) {
			return false;
		}
		return switch (kind) {
			case "backpackBlock" -> minecraft.screen instanceof BackpackScreen && minecraft.player.containerMenu instanceof BackpackContainer menu
					&& menu.getBackpackContext().getType() == BackpackContext.ContextType.BLOCK_BACKPACK
					&& menu.getBlockPosition().filter(target()::equals).isPresent();
			case "backpackItem" -> minecraft.screen instanceof BackpackScreen && minecraft.player.containerMenu instanceof BackpackContainer menu
					&& menu.getBackpackContext().getType() == BackpackContext.ContextType.ITEM_BACKPACK && menu.getBlockPosition().isEmpty();
			case "storageBlock" -> (minecraft.screen instanceof StorageScreen || minecraft.screen instanceof TankScreen)
					&& minecraft.player.containerMenu instanceof StorageContainerMenu menu && menu.getBlockPosition().filter(target()::equals).isPresent();
			default -> throw new IllegalArgumentException("Unknown menu kind " + kind);
		};
	}
	public boolean isExpectedMenuTank() {
		Minecraft minecraft = minecraft();
		return minecraft.player != null && minecraft.screen instanceof TankScreen && minecraft.player.containerMenu instanceof TankContainerMenu menu
				&& menu.getBlockPosition().filter(target()::equals).isPresent();
	}
	public boolean isExpectedMenu(String kind, String ref) {
		if (!kind.equals("moving")) {
			return isExpectedMenu(kind);
		}
		Minecraft minecraft = minecraft();
		return minecraft.player != null && ((minecraft.screen instanceof MovingStorageScreen
				&& minecraft.player.containerMenu instanceof MovingStorageContainerMenu<?> menu
				&& menu.getStorageEntity().filter(entity -> entity == values.require(ref, MovingStorageEntityHandle.class).findClient(minecraft)).isPresent())
				|| (minecraft.screen instanceof TankScreen<?> && minecraft.player.containerMenu instanceof MovingTankContainerMenu tankMenu && tankMenu
						.getEntity().filter(entity -> entity == values.require(ref, MovingStorageEntityHandle.class).findClient(minecraft)).isPresent()));
	}

	public boolean isExpectedServerMenu(ServerPlayer player, String kind) {
		return switch (kind) {
			case "backpackBlock" ->
				player.containerMenu instanceof BackpackContainer menu && menu.getBackpackContext().getType() == BackpackContext.ContextType.BLOCK_BACKPACK
						&& menu.getBlockPosition().filter(target()::equals).isPresent();
			case "backpackItem" -> player.containerMenu instanceof BackpackContainer menu
					&& menu.getBackpackContext().getType() == BackpackContext.ContextType.ITEM_BACKPACK && menu.getBlockPosition().isEmpty();
			case "storageBlock" -> player.containerMenu instanceof StorageContainerMenu menu && menu.getBlockPosition().filter(target()::equals).isPresent();
			default -> throw new IllegalArgumentException("Unknown menu kind " + kind);
		};
	}

	public void putClientMenuDiagnostic() {
		Minecraft minecraft = minecraft();
		putDiagnostic("clientMenu", minecraft.player == null ? "none" : minecraft.player.containerMenu.getClass().getName());
	}

	public void putServerMenuDiagnostic(ServerPlayer player) {
		putDiagnostic("serverMenu", player.containerMenu.getClass().getName());
	}
}
