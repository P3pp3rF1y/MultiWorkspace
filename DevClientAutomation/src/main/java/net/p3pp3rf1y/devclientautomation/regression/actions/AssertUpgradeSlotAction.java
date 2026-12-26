package net.p3pp3rf1y.devclientautomation.regression.actions;

import com.google.gson.JsonObject;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.p3pp3rf1y.sophisticatedcore.common.gui.StorageContainerMenuBase;
import net.p3pp3rf1y.sophisticatedcore.common.gui.UpgradeContainerBase;

import javax.annotation.Nullable;

import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;

public final class AssertUpgradeSlotAction extends TypedRegressionAction<AssertUpgradeSlotAction.Arguments> {
	public record Arguments(int upgrade, int slot, String item, int count, int timeoutTicks, int stableTicks) {
	}

	public AssertUpgradeSlotAction() {
		super("assert.upgradeSlot", "2", Set.of("minecraft:client", "sophisticatedcore"));
	}

	@Override
	protected Arguments parseArguments(JsonObject args, String description) {
		requireOnly(args, Set.of("upgrade", "slot", "item", "count", "timeoutTicks", "stableTicks"), description);
		int timeout = optionalNonNegativeInt(args, "timeoutTicks", 100, description);
		if (timeout == 0) {
			throw new IllegalArgumentException(description + " timeoutTicks must be positive");
		}
		return new Arguments(optionalNonNegativeInt(args, "upgrade", 0, description), optionalNonNegativeInt(args, "slot", 0, description),
				requireString(args, "item", description), optionalNonNegativeInt(args, "count", 1, description), timeout,
				optionalNonNegativeInt(args, "stableTicks", 0, description));
	}

	@Override
	protected RegressionActionExecution start(RegressionExecutionContext context, Arguments arguments) {
		if (!context.isPeerClient() && usesStableWindow(arguments)) {
			return observeStableWindow(context, arguments);
		}
		return new TickRegressionActionExecution(context) {
			@Nullable
			private CompletableFuture<Void> serverStack;
			private ItemStack observedServerStack = ItemStack.EMPTY;
			private ItemStack lastServerStack = ItemStack.EMPTY;
			private int observedServerTick;
			private int ticks;
			private int lastMatchingServerTick = -1;
			private int stableServerTicks;
			private int matchingClientTicks;

			@Override
			public RegressionActionProgress tick() {
				ticks++;
				ItemStack client = stack(context.minecraft().player.containerMenu, context.isPeerClient());
				if (context.isPeerClient()) {
					return checkPeer(client);
				}
				if (!matches(client)) {
					lastMatchingServerTick = -1;
					stableServerTicks = 0;
				}
				if (serverStack == null) {
					requestServerStack();
				}
				RegressionActionProgress progress = await(serverStack);
				if (progress == RegressionActionProgress.FAILED) {
					return progress;
				}
				if (progress == RegressionActionProgress.PASSED) {
					lastServerStack = observedServerStack;
					recordSample(lastServerStack, client);
					if (lastMatchingServerTick >= 0 && stableServerTicks >= arguments.stableTicks()) {
						return RegressionActionProgress.PASSED;
					}
					if (ticks < arguments.timeoutTicks()) {
						requestServerStack();
					}
				}
				return ticks >= arguments.timeoutTicks()
						? failAssertion("Upgrade slot did not synchronize expected " + arguments.count() + " " + arguments.item() + "; server="
								+ lastServerStack + ", client=" + client)
						: RegressionActionProgress.WAITING;
			}

			private void requestServerStack() {
				serverStack = context.onServer(player -> {
					observedServerStack = stack(player.containerMenu, false).copy();
					observedServerTick = player.tickCount;
				});
			}

			private void recordSample(ItemStack server, ItemStack client) {
				if (!matches(server) || !matches(client)) {
					lastMatchingServerTick = -1;
					stableServerTicks = 0;
				} else if (lastMatchingServerTick < 0 || observedServerTick != lastMatchingServerTick) {
					stableServerTicks = lastMatchingServerTick >= 0 && observedServerTick - lastMatchingServerTick == 1 ? stableServerTicks + 1 : 0;
					lastMatchingServerTick = observedServerTick;
				}
				observe(Map.of("upgrade", arguments.upgrade(), "slot", arguments.slot(), "item", arguments.item(), "count", arguments.count()),
						Map.of("server", server.toString(), "client", client.toString(), "elapsedTicks", ticks, "stableServerTicks", stableServerTicks));
			}

			private RegressionActionProgress checkPeer(ItemStack client) {
				matchingClientTicks = matches(client) ? matchingClientTicks + 1 : 0;
				observe(Map.of("upgrade", arguments.upgrade(), "slot", arguments.slot(), "item", arguments.item(), "count", arguments.count()),
						Map.of("client", client.toString(), "elapsedTicks", ticks));
				if (matchingClientTicks > arguments.stableTicks()) {
					return RegressionActionProgress.PASSED;
				}
				return ticks >= arguments.timeoutTicks()
						? failAssertion("Peer upgrade slot did not synchronize expected " + arguments.count() + " " + arguments.item() + "; client=" + client)
						: RegressionActionProgress.WAITING;
			}

			private ItemStack stack(AbstractContainerMenu container, boolean requireOpen) {
				if (!(container instanceof StorageContainerMenuBase<?> menu)) {
					throw RegressionActionFailure.infrastructure("Storage menu is not active for upgrade slot assertion");
				}
				UpgradeContainerBase<?, ?> upgrade = menu.getUpgradeContainers().get(arguments.upgrade());
				if (upgrade == null || arguments.slot() >= upgrade.getSlots().size()) {
					throw RegressionActionFailure.infrastructure("Menu has no upgrade " + arguments.upgrade() + " slot " + arguments.slot());
				}
				if (requireOpen && !upgrade.isOpen()) {
					throw RegressionActionFailure.infrastructure("Peer upgrade tab is no longer open");
				}
				return upgrade.getSlots().get(arguments.slot()).getItem();
			}

			private boolean matches(ItemStack stack) {
				return AssertUpgradeSlotAction.matches(arguments, stack);
			}
		};
	}

	private RegressionActionExecution observeStableWindow(RegressionExecutionContext context, Arguments arguments) {
		return new TickRegressionActionExecution(context) {
			private final StableWindow<ItemStack> window = new StableWindow<>();
			private final Consumer<ServerTickEvent.Post> listener = this::sampleServer;
			private MinecraftServer server;
			private LocalPlayer clientPlayer;
			private AbstractContainerMenu clientMenu;
			private Slot clientSlot;
			private UUID playerId;
			private Class<?> menuType;
			private int menuId;
			// Only the integrated server callback binds or reads these identities.
			private ServerPlayer serverPlayer;
			private AbstractContainerMenu serverMenu;
			private Slot serverSlot;
			private boolean registered;
			private int ticks;

			@Override
			public RegressionActionProgress tick() {
				ticks++;
				try {
					if (ticks == 1) {
						server = context.minecraft().getSingleplayerServer();
						clientPlayer = context.minecraft().player;
						if (server == null || clientPlayer == null) {
							close();
							return fail("Integrated server or client player is unavailable for upgrade slot observation");
						}
						clientMenu = clientPlayer.containerMenu;
						clientSlot = slot(clientMenu, arguments);
						if (clientSlot == null) {
							close();
							return fail("Storage menu has no upgrade " + arguments.upgrade() + " slot " + arguments.slot());
						}
						playerId = clientPlayer.getUUID();
						menuType = clientMenu.getClass();
						menuId = clientMenu.containerId;
						context.registerClientRestoration("upgrade-slot-window-" + UUID.randomUUID(), this::close);
						NeoForge.EVENT_BUS.addListener(listener);
						registered = true;
					}
					boolean sameClient = context.minecraft().getSingleplayerServer() == server && context.minecraft().player == clientPlayer
							&& clientPlayer.containerMenu == clientMenu && slot(clientMenu, arguments) == clientSlot;
					ItemStack client = sameClient ? clientSlot.getItem() : ItemStack.EMPTY;
					WindowRead<ItemStack> read = window.read(sameClient && matches(arguments, client));
					ServerSample<ItemStack> sample = read.sample();
					String clientStatus = sameClient ? client.toString() : "client identity changed";
					String serverStatus = sample == null ? "no server post-tick sample" : sample.status() + ": " + sample.stack();
					observe(Map.of("upgrade", arguments.upgrade(), "slot", arguments.slot(), "item", arguments.item(), "count", arguments.count(),
							"stableTicks", arguments.stableTicks(), "menuId", menuId),
							Map.of("server", serverStatus, "client", clientStatus, "elapsedTicks", ticks, "stableServerTicks", read.elapsed(), "serverTick",
									sample == null ? -1 : sample.tick(), "serverRunStart", sample == null ? -1 : sample.runStart()));
					RegressionActionProgress progress = read.progress(arguments, ticks);
					if (progress == RegressionActionProgress.PASSED) {
						close();
						return RegressionActionProgress.PASSED;
					}
					if (progress == RegressionActionProgress.FAILED) {
						close();
						return failAssertion("Upgrade slot did not sustain the paired window for " + arguments.count() + " " + arguments.item() + "; server="
								+ serverStatus + ", client=" + clientStatus);
					}
					return RegressionActionProgress.WAITING;
				} catch (RuntimeException e) {
					close();
					throw e;
				}
			}

			private void sampleServer(ServerTickEvent.Post event) {
				if (event.getServer() != server) {
					return;
				}
				int tick = event.getServer().getTickCount();
				try {
					ServerPlayer player = server.getPlayerList().getPlayer(playerId);
					AbstractContainerMenu menu = player == null ? null : player.containerMenu;
					Slot current = menu != null && menu.getClass() == menuType && menu.containerId == menuId ? slot(menu, arguments) : null;
					if (serverSlot == null && current != null) {
						serverPlayer = player;
						serverMenu = menu;
						serverSlot = current;
					}
					if (current == null || player != serverPlayer || menu != serverMenu || current != serverSlot) {
						window.publish(tick, false, ItemStack.EMPTY, "server player/menu/slot identity missing or changed");
						return;
					}
					ItemStack stack = current.getItem().copy();
					boolean matched = matches(arguments, stack);
					window.publish(tick, matched, stack, matched ? "matched" : "stack mismatch");
				} catch (RuntimeException e) {
					window.publish(tick, false, ItemStack.EMPTY, "observation failed: " + e);
				}
			}

			private void close() {
				window.close();
				if (registered) {
					registered = false;
					NeoForge.EVENT_BUS.unregister(listener);
				}
			}
		};
	}

	@Nullable
	private static Slot slot(AbstractContainerMenu container, Arguments arguments) {
		if (!(container instanceof StorageContainerMenuBase<?> menu)) {
			return null;
		}
		UpgradeContainerBase<?, ?> upgrade = menu.getUpgradeContainers().get(arguments.upgrade());
		return upgrade == null || arguments.slot() >= upgrade.getSlots().size() ? null : upgrade.getSlots().get(arguments.slot());
	}

	private static boolean matches(Arguments arguments, ItemStack stack) {
		return arguments.count() == 0
				? stack.isEmpty()
				: BuiltInRegistries.ITEM.getKey(stack.getItem()).toString().equals(arguments.item()) && stack.getCount() == arguments.count();
	}

	static boolean usesStableWindow(Arguments arguments) {
		return arguments.stableTicks() > 0;
	}

	record ServerSample<T>(int tick, int runStart, boolean matched, T stack, String status) {
	}

	record WindowRead<T>(@Nullable ServerSample<T> sample, int elapsed) {
		RegressionActionProgress progress(Arguments arguments, int actionTicks) {
			if (elapsed >= arguments.stableTicks()) {
				return RegressionActionProgress.PASSED;
			}
			return actionTicks >= arguments.timeoutTicks() ? RegressionActionProgress.FAILED : RegressionActionProgress.WAITING;
		}
	}

	static final class StableWindow<T> {
		private boolean closed;
		private ServerSample<T> latest;
		private int pairedRunStart = -1;
		private int firstPairedTick = -1;
		private int lastServerTickAtClientMismatch = -1;

		synchronized void publish(int tick, boolean matched, T stack, String status) {
			if (closed) {
				return;
			}
			if (latest != null && tick == latest.tick() && matched) {
				return; // A duplicate cannot advance a run or erase a failed sample for this tick.
			}
			int runStart = matched && latest != null && latest.matched() && tick - latest.tick() == 1 ? latest.runStart() : tick;
			latest = new ServerSample<>(tick, runStart, matched, stack, status);
		}

		synchronized WindowRead<T> read(boolean clientMatched) {
			if (!clientMatched && latest != null) {
				lastServerTickAtClientMismatch = latest.tick();
			}
			if (closed || latest == null || !latest.matched() || !clientMatched || latest.tick() == lastServerTickAtClientMismatch) {
				pairedRunStart = -1;
				firstPairedTick = -1;
				return new WindowRead<>(latest, 0);
			}
			if (firstPairedTick < 0 || pairedRunStart != latest.runStart()) {
				pairedRunStart = latest.runStart();
				firstPairedTick = latest.tick();
			}
			return new WindowRead<>(latest, latest.tick() - firstPairedTick);
		}

		synchronized void close() {
			closed = true;
		}
	}
}
