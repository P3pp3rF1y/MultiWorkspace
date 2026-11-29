package net.p3pp3rf1y.devclientautomation.regression.actions;

import com.google.gson.JsonObject;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.items.ItemStackHandler;
import net.p3pp3rf1y.sophisticatedcore.inventory.InventoryHandler;
import net.p3pp3rf1y.sophisticatedstorage.block.ItemContentsStorage;
import net.p3pp3rf1y.sophisticatedstorage.block.StorageBlockEntity;
import net.p3pp3rf1y.sophisticatedstorage.block.StorageWrapper;
import net.p3pp3rf1y.sophisticatedstorage.item.StorageBlockItem;

import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

/** Independently observes client and server stack NBT without loading contents for fresh previews. */
public final class AssertShulkerPreviewStateAction extends TypedRegressionAction<AssertShulkerPreviewStateAction.Arguments> {
	public record Arguments(int slot, String item, boolean uuid, String marker, int markerCount, int timeoutTicks) {
	}
	private record Observation(String item, int count, String uuid, String tag, int markerCount) {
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
		String item = requireString(args, "item", description);
		String marker = optionalString(args, "marker", "minecraft:air", description);
		if (!item.matches("(?:[a-z0-9_.-]+:)?[a-z0-9/._-]+") || !marker.matches("(?:[a-z0-9_.-]+:)?[a-z0-9/._-]+")) {
			throw new IllegalArgumentException("Invalid shulker item or marker resource location on " + description);
		}
		return new Arguments(requireNonNegativeInt(args, "slot", description), item, uuid, marker, markerCount,
				optionalPositiveInt(args, "timeoutTicks", 40, description));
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
				Observation clientObservation = AssertShulkerPreviewStateAction.observe(context.minecraft().player.getInventory().getItem(arguments.slot()),
						-1);
				String mismatch = mismatch(arguments, clientObservation, "client");
				if (mismatch == null) {
					mismatch = mismatch(arguments, serverObservation, "server");
				}
				boolean sameState = arguments.uuid()
						? !clientObservation.uuid().isEmpty() && clientObservation.uuid().equals(serverObservation.uuid())
						: clientObservation.tag().equals(serverObservation.tag());
				observe(Map.of("item", arguments.item(), "uuid", arguments.uuid(), "markerCount", arguments.markerCount()),
						Map.of("client", clientObservation, "server", serverObservation, "sameState", sameState));
				context.putDiagnostic("shulkerPreviewState", Map.of("client", clientObservation, "server", serverObservation, "sameState", sameState));
				if (mismatch == null && sameState) {
					return RegressionActionProgress.PASSED;
				}
				if (context.minecraft().player.tickCount >= deadline) {
					return failAssertion((mismatch == null ? "Client/server shulker NBT differs" : mismatch) + "; client=" + clientObservation + "; server="
							+ serverObservation);
				}
				server = null;
				return RegressionActionProgress.WAITING;
			}
		};
	}

	private static Observation observeServer(ServerPlayer player, Arguments arguments) {
		ItemStack stack = player.getInventory().getItem(arguments.slot());
		UUID uuid = StorageBlockItem.getContentsUuid(stack).orElse(null);
		int markerCount = 0;
		if (uuid != null && arguments.uuid()) {
			markerCount = ItemContentsStorage.get().getStorageContents(uuid).map(contents -> {
				ItemStackHandler inventory = new ItemStackHandler();
				inventory.deserializeNBT(contents.getCompound(StorageBlockEntity.STORAGE_WRAPPER_TAG).getCompound(StorageWrapper.CONTENTS_TAG)
						.getCompound(InventoryHandler.INVENTORY_TAG));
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
		return observe(stack, markerCount);
	}

	private static Observation observe(ItemStack stack, int markerCount) {
		return new Observation(String.valueOf(BuiltInRegistries.ITEM.getKey(stack.getItem())), stack.getCount(),
				StorageBlockItem.getContentsUuid(stack).map(UUID::toString).orElse(""), stack.getTag() == null ? "" : stack.getTag().toString(), markerCount);
	}

	private static String mismatch(Arguments arguments, Observation observation, String side) {
		Item expected = BuiltInRegistries.ITEM.getOptional(new ResourceLocation(arguments.item()))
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
		return BuiltInRegistries.ITEM.getOptional(new ResourceLocation(arguments.marker()))
				.orElseThrow(() -> new IllegalArgumentException("Unknown marker item " + arguments.marker()));
	}
}
