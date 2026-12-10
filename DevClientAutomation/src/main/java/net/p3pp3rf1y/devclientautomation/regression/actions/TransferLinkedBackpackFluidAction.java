package net.p3pp3rf1y.devclientautomation.regression.actions;

import com.google.gson.JsonObject;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.material.Fluids;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.fluids.capability.IFluidHandler;
import net.neoforged.neoforge.fluids.capability.IFluidHandlerItem;
import net.p3pp3rf1y.sophisticatedbackpacks.backpack.BackpackItem;
import net.p3pp3rf1y.sophisticatedbackpacks.backpack.wrapper.BackpackLinkedStorageResolver;
import net.p3pp3rf1y.sophisticatedcore.init.ModCoreDataComponents;
import org.jetbrains.annotations.Nullable;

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
						if (!(stack.getItem() instanceof BackpackItem) || !stack.has(ModCoreDataComponents.LINKED_STORAGE_ENDPOINT)) {
							throw RegressionActionFailure.infrastructure("Slot " + arguments.slot() + " is not a linked backpack endpoint");
						}
						IFluidHandlerItem itemHandler = stack.getCapability(Capabilities.FluidHandler.ITEM);
						if (itemHandler == null) {
							throw RegressionActionFailure.infrastructure("Linked backpack has no item fluid capability");
						}
						if (itemHandler.getContainer() != stack) {
							throw RegressionActionFailure.assertion("Item fluid handler did not retain the physical endpoint stack");
						}
						IFluidHandler canonical = BackpackLinkedStorageResolver.resolveCanonicalHost(player.serverLevel(), stack)
								.flatMap(wrapper -> wrapper.getFluidHandler())
								.orElseThrow(() -> RegressionActionFailure.infrastructure("Linked group has no canonical fluid handler"));
						int transferred = arguments.operation().equals("fill")
								? itemHandler.fill(new FluidStack(Fluids.WATER, arguments.amount()), IFluidHandler.FluidAction.EXECUTE)
								: itemHandler.drain(arguments.amount(), IFluidHandler.FluidAction.EXECUTE).getAmount();
						int canonicalAmount = canonical.getFluidInTank(0).getAmount();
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
}
