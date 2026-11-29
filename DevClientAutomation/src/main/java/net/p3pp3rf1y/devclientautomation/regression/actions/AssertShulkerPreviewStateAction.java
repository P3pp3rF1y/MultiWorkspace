package net.p3pp3rf1y.devclientautomation.regression.actions;

import com.google.gson.JsonObject;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.items.ItemStackHandler;
import net.p3pp3rf1y.sophisticatedcore.init.ModCoreDataComponents;
import net.p3pp3rf1y.sophisticatedcore.inventory.InventoryHandler;
import net.p3pp3rf1y.sophisticatedstorage.block.ItemContentsStorage;
import net.p3pp3rf1y.sophisticatedstorage.block.StorageBlockEntity;
import net.p3pp3rf1y.sophisticatedstorage.block.StorageWrapper;

import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

/** Independently observes client and server state of a crafted shulker without allocating a preview backend. */
public final class AssertShulkerPreviewStateAction extends TypedRegressionAction<AssertShulkerPreviewStateAction.Arguments> {
	public record Arguments(int slot, String item, boolean uuid, String marker, int markerCount, int timeoutTicks) {
	}
	private record Observation(String item, int count, String uuid, String components, int markerCount) {
	}

	public AssertShulkerPreviewStateAction() {
		super("assert.shulkerPreviewState", "1", Set.of("minecraft:client", "sophisticatedstorage"));
	}

	@Override
	protected Arguments parseArguments(JsonObject args, String description) {
		requireOnly(args, Set.of("slot", "item", "uuid", "marker", "markerCount", "timeoutTicks"), description);
		int markerCount = optionalNonNegativeInt(args, "markerCount", 0, description);
		boolean uuid = optionalBoolean(args, "uuid", false, description);
		if (!uuid && markerCount != 0) {
			throw new IllegalArgumentException("markerCount requires uuid=true on " + description);
		}
		return new Arguments(requireNonNegativeInt(args, "slot", description), requireString(args, "item", description), uuid,
				optionalString(args, "marker", "minecraft:air", description), markerCount, optionalPositiveInt(args, "timeoutTicks", 40, description));
	}

	@Override
	protected RegressionActionExecution start(RegressionExecutionContext context, Arguments arguments) {
		return new TickRegressionActionExecution(context) {
			private CompletableFuture<Observation> server;
			private int deadline = -1;

			@Override
			public RegressionActionProgress tick() {
				if (deadline < 0) {
					deadline = context.minecraft().player.tickCount + arguments.timeoutTicks();
				}
				if (server == null) {
					server = context.onServerResult(player -> observeServer(player, arguments));
					return RegressionActionProgress.WAITING;
				}
				if (!server.isDone()) {
					return RegressionActionProgress.WAITING;
				}
				Observation serverObservation;
				try {
					serverObservation = server.join();
				} catch (RuntimeException e) {
					return fail("Server shulker observation failed: " + e.getMessage());
				}
				Observation clientObservation = observeClient(context.minecraft().player.getInventory().getItem(arguments.slot()));
				String mismatch = mismatch(arguments, clientObservation, "client");
				if (mismatch == null) {
					mismatch = mismatch(arguments, serverObservation, "server");
				}
				boolean sameState = arguments.uuid()
						? !clientObservation.uuid().isEmpty() && clientObservation.uuid().equals(serverObservation.uuid())
						: clientObservation.components().equals(serverObservation.components());
				observe(Map.of("item", arguments.item(), "uuid", arguments.uuid(), "markerCount", arguments.markerCount()),
						Map.of("client", clientObservation, "server", serverObservation, "sameState", sameState));
				context.putDiagnostic("shulkerPreviewState", Map.of("client", clientObservation, "server", serverObservation, "sameState", sameState));
				if (mismatch == null && sameState) {
					return RegressionActionProgress.PASSED;
				}
				if (context.minecraft().player.tickCount >= deadline) {
					return failAssertion((mismatch == null ? "Client/server shulker components differ" : mismatch) + "; client=" + clientObservation
							+ "; server=" + serverObservation);
				}
				server = null;
				return RegressionActionProgress.WAITING;
			}
		};
	}

	private static Observation observeServer(ServerPlayer player, Arguments arguments) {
		ItemStack stack = player.getInventory().getItem(arguments.slot());
		UUID uuid = stack.get(ModCoreDataComponents.STORAGE_UUID);
		int markerCount = 0;
		if (uuid != null && arguments.uuid()) {
			markerCount = ItemContentsStorage.get().getStorageContents(uuid).map(contents -> {
				ItemStackHandler inventory = new ItemStackHandler();
				inventory.deserializeNBT(player.registryAccess(), contents.getCompound(StorageBlockEntity.STORAGE_WRAPPER_TAG)
						.getCompound(StorageWrapper.CONTENTS_TAG).getCompound(InventoryHandler.INVENTORY_TAG));
				int total = 0;
				for (int i = 0; i < inventory.getSlots(); i++) {
					ItemStack contained = inventory.getStackInSlot(i);
					if (contained.is(marker(arguments))) {
						total += contained.getCount();
					}
				}
				return total;
			}).orElse(-1);
		}
		return observation(stack, markerCount);
	}

	private static Observation observeClient(ItemStack stack) {
		return observation(stack, -1);
	}

	private static Observation observation(ItemStack stack, int markerCount) {
		UUID uuid = stack.get(ModCoreDataComponents.STORAGE_UUID);
		return new Observation(String.valueOf(BuiltInRegistries.ITEM.getKey(stack.getItem())), stack.getCount(), uuid == null ? "" : uuid.toString(),
				stack.getComponents().toString(), markerCount);
	}

	private static String mismatch(Arguments arguments, Observation observation, String side) {
		Item expected = BuiltInRegistries.ITEM.getOptional(ResourceLocation.parse(arguments.item()))
				.orElseThrow(() -> new IllegalArgumentException("Unknown shulker item " + arguments.item()));
		if (!observation.item().equals(BuiltInRegistries.ITEM.getKey(expected).toString()) || observation.count() != 1) {
			return side + " stack is not one " + arguments.item();
		}
		if (observation.uuid().isEmpty() == arguments.uuid()) {
			return side + " storage UUID expectation differs";
		}
		if (!arguments.uuid() || side.equals("client")) {
			return null;
		}
		return observation.markerCount() == arguments.markerCount()
				? null
				: side + " marker count expected " + arguments.markerCount() + ", actual " + observation.markerCount();
	}

	private static Item marker(Arguments arguments) {
		return BuiltInRegistries.ITEM.getOptional(ResourceLocation.parse(arguments.marker()))
				.orElseThrow(() -> new IllegalArgumentException("Unknown marker item " + arguments.marker()));
	}
}
