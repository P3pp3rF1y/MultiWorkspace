package net.p3pp3rf1y.devclientautomation.regression.actions;

import com.google.gson.JsonObject;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.material.Fluids;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.transfer.ResourceHandler;
import net.neoforged.neoforge.transfer.access.ItemAccess;
import net.neoforged.neoforge.transfer.fluid.FluidResource;
import net.neoforged.neoforge.transfer.transaction.Transaction;
import net.p3pp3rf1y.sophisticatedbackpacks.backpack.BackpackItem;
import net.p3pp3rf1y.sophisticatedbackpacks.backpack.wrapper.BackpackLinkedStorageResolver;
import net.p3pp3rf1y.sophisticatedcore.init.ModCoreDataComponents;

import javax.annotation.Nullable;

import java.util.Set;
import java.util.concurrent.CompletableFuture;

public final class TransferLinkedBackpackFluidAction extends TypedRegressionAction<TransferLinkedBackpackFluidAction.Arguments> {
	public record Arguments(int slot, String operation, int amount, int expected, int canonicalAmount) {
	}

	public TransferLinkedBackpackFluidAction() {
		super("capability.transferLinkedBackpackFluid", "1", Set.of("minecraft:client", "sophisticatedbackpacks"));
	}

	@Override
	protected Arguments parseArguments(JsonObject args, String description) {
		requireOnly(args, Set.of("slot", "operation", "amount", "expected", "canonicalAmount"), description);
		int slot = optionalNonNegativeInt(args, "slot", 0, description);
		if (slot > 35) {
			throw new IllegalArgumentException(description + " slot must be between 0 and 35");
		}
		String operation = requireString(args, "operation", description);
		if (!Set.of("fill", "drain").contains(operation)) {
			throw new IllegalArgumentException(description + " operation must be fill or drain");
		}
		return new Arguments(slot, operation, requirePositiveInt(args, "amount", description), optionalNonNegativeInt(args, "expected", 0, description),
				requireNonNegativeInt(args, "canonicalAmount", description));
	}

	@Override
	protected RegressionActionExecution start(RegressionExecutionContext context, Arguments arguments) {
		return new TickRegressionActionExecution(context) {
			@Nullable
			private CompletableFuture<Void> future;

			@Override
			public RegressionActionProgress tick() {
				if (future == null) {
					future = context.onServer(player -> {
						ItemStack stack = player.getInventory().getItem(arguments.slot());
						var endpoint = stack.get(ModCoreDataComponents.LINKED_STORAGE_ENDPOINT);
						if (!(stack.getItem() instanceof BackpackItem) || endpoint == null) {
							throw RegressionActionFailure.infrastructure("Slot " + arguments.slot() + " is not a linked backpack endpoint");
						}
						ResourceHandler<FluidResource> itemHandler = ItemAccess.forPlayerSlot(player, arguments.slot()).getCapability(Capabilities.Fluid.ITEM);
						if (itemHandler == null) {
							throw RegressionActionFailure.infrastructure("Linked backpack has no item fluid capability");
						}
						var canonical = BackpackLinkedStorageResolver.resolveCanonicalHost(player.level(), stack).flatMap(wrapper -> wrapper.getFluidHandler())
								.orElseThrow(() -> RegressionActionFailure.infrastructure("Linked group has no canonical fluid handler"));
						int transferred;
						try (Transaction transaction = Transaction.openRoot()) {
							transferred = arguments.operation().equals("fill")
									? itemHandler.insert(FluidResource.of(Fluids.WATER), arguments.amount(), transaction)
									: drain(itemHandler, arguments.amount(), transaction);
							transaction.commit();
						}
						ItemStack current = player.getInventory().getItem(arguments.slot());
						if (current != stack || !endpoint.equals(current.get(ModCoreDataComponents.LINKED_STORAGE_ENDPOINT))) {
							throw RegressionActionFailure.assertion("Item fluid handler did not retain the physical endpoint stack");
						}
						int canonicalAmount = canonical.getAmountAsInt(0);
						if (transferred != arguments.expected() || canonicalAmount != arguments.canonicalAmount()) {
							throw RegressionActionFailure.assertion("Physical item transferred " + transferred + " (expected " + arguments.expected()
									+ "), canonical amount " + canonicalAmount + " (expected " + arguments.canonicalAmount() + ")");
						}
					});
				}
				return await(future);
			}
		};
	}

	private static int drain(ResourceHandler<FluidResource> handler, int amount, Transaction transaction) {
		for (int index = 0; index < handler.size(); index++) {
			FluidResource resource = handler.getResource(index);
			if (!resource.isEmpty()) {
				return handler.extract(resource, amount, transaction);
			}
		}
		return 0;
	}
}
