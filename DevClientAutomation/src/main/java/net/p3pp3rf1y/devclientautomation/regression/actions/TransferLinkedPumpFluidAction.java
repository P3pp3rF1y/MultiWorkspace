package net.p3pp3rf1y.devclientautomation.regression.actions;

import com.google.gson.JsonObject;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.fluids.capability.IFluidHandler;
import net.neoforged.neoforge.fluids.capability.IFluidHandlerItem;
import net.p3pp3rf1y.sophisticatedbackpacks.backpack.BackpackItem;
import net.p3pp3rf1y.sophisticatedbackpacks.backpack.wrapper.BackpackLinkedStorageResolver;
import net.p3pp3rf1y.sophisticatedbackpacks.init.ModItems;
import net.p3pp3rf1y.sophisticatedcore.init.ModCoreDataComponents;
import net.p3pp3rf1y.sophisticatedcore.linkedstorage.LinkedStorageEndpointData;
import net.p3pp3rf1y.sophisticatedcore.upgrades.pump.PumpUpgradeWrapper;
import org.jetbrains.annotations.Nullable;

import java.util.Set;
import java.util.concurrent.CompletableFuture;

public final class TransferLinkedPumpFluidAction extends TypedRegressionAction<TransferLinkedPumpFluidAction.Arguments> {
	public record Arguments(int hostSlot, String direction, String held) {
	}

	public TransferLinkedPumpFluidAction() {
		super("capability.transferLinkedPumpFluid", "1", Set.of("minecraft:client", "sophisticatedbackpacks"));
	}

	@Override
	protected Arguments parseArguments(JsonObject args, String description) {
		requireOnly(args, Set.of("hostSlot", "direction", "held"), description);
		int slot = optionalNonNegativeInt(args, "hostSlot", 8, description);
		if (slot > 35) {
			throw new IllegalArgumentException(description + " hostSlot must be between 0 and 35");
		}
		String direction = requireString(args, "direction", description);
		String held = requireString(args, "held", description);
		if (!Set.of("input", "output").contains(direction) || !Set.of("otherGroup", "bucket").contains(held)) {
			throw new IllegalArgumentException(description + " requires direction input/output and held otherGroup/bucket");
		}
		return new Arguments(slot, direction, held);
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
						ItemStack host = player.getInventory().getItem(arguments.hostSlot());
						ItemStack hand = player.getMainHandItem();
						LinkedStorageEndpointData hostEndpoint = host.get(ModCoreDataComponents.LINKED_STORAGE_ENDPOINT);
						if (!(host.getItem() instanceof BackpackItem) || hostEndpoint == null || host == hand) {
							throw RegressionActionFailure.infrastructure("Pump host must be a separate linked backpack endpoint");
						}
						boolean input = arguments.direction().equals("input");
						boolean otherGroup = arguments.held().equals("otherGroup");
						if (otherGroup) {
							LinkedStorageEndpointData handEndpoint = hand.get(ModCoreDataComponents.LINKED_STORAGE_ENDPOINT);
							if (!(hand.getItem() instanceof BackpackItem) || handEndpoint == null || hostEndpoint.groupId().equals(handEndpoint.groupId())) {
								throw RegressionActionFailure.infrastructure("Held item must be a linked backpack in a different group");
							}
						} else if (!hand.is(input ? Items.WATER_BUCKET : Items.BUCKET)) {
							throw RegressionActionFailure.infrastructure("Held bucket has incorrect initial fluid state");
						}
						IFluidHandlerItem handFluid = hand.getCapability(Capabilities.FluidHandler.ITEM);
						if (handFluid == null) {
							throw RegressionActionFailure.infrastructure("Held item has no item fluid capability");
						}
						if (otherGroup && handFluid.getContainer() != hand) {
							throw RegressionActionFailure.assertion("Held linked item capability does not retain the physical endpoint");
						}
						var hostWrapper = BackpackLinkedStorageResolver.resolveCanonicalHost(player.serverLevel(), host)
								.orElseThrow(() -> RegressionActionFailure.infrastructure("Host has no canonical backpack wrapper"));
						IFluidHandler hostFluid = hostWrapper.getFluidHandler()
								.orElseThrow(() -> RegressionActionFailure.infrastructure("Host has no canonical fluid handler"));
						IFluidHandler heldFluid = otherGroup
								? BackpackLinkedStorageResolver.resolveCanonicalHost(player.serverLevel(), hand).flatMap(wrapper -> wrapper.getFluidHandler())
										.orElseThrow(() -> RegressionActionFailure.infrastructure("Other group has no canonical fluid handler"))
								: handFluid;
						int initialHost = hostFluid.getFluidInTank(0).getAmount();
						int initialHeld = heldFluid.getFluidInTank(0).getAmount();
						if (initialHost != (input ? 0 : 1000) || initialHeld != (input ? 1000 : 0)) {
							throw RegressionActionFailure.assertion("Pump starting fluid amounts differ: host=" + initialHost + ", held=" + initialHeld);
						}
						// Install and tick on the same server task to avoid racing inventoryTick.
						hostWrapper.getInventoryHandler();
						hostWrapper.getUpgradeHandler().setStackInSlot(1, new ItemStack(ModItems.ADVANCED_PUMP_UPGRADE.get()));
						var wrappers = hostWrapper.getUpgradeHandler().getTypeWrappers(ModItems.ADVANCED_PUMP_UPGRADE.get().getType());
						if (wrappers.size() != 1) {
							throw RegressionActionFailure.infrastructure("Expected one installed advanced pump on host, found " + wrappers.size());
						}
						PumpUpgradeWrapper pump = wrappers.getFirst();
						if (!pump.shouldInteractWithHand()) {
							throw RegressionActionFailure.infrastructure("Advanced pump has hand interaction disabled");
						}
						pump.setIsInput(input);
						pump.tick(player, player.serverLevel(), player.blockPosition());
						ItemStack afterHand = player.getMainHandItem();
						IFluidHandler afterFluid = otherGroup
								? BackpackLinkedStorageResolver.resolveCanonicalHost(player.serverLevel(), afterHand)
										.flatMap(wrapper -> wrapper.getFluidHandler()).orElse(null)
								: afterHand.getCapability(Capabilities.FluidHandler.ITEM);
						if (afterFluid == null) {
							throw RegressionActionFailure.assertion("Held item lost its fluid handler after pump transfer");
						}
						int afterHost = hostFluid.getFluidInTank(0).getAmount();
						int afterHeld = afterFluid.getFluidInTank(0).getAmount();
						if (afterHost != (input ? 1000 : 0) || afterHeld != (input ? 0 : 1000)
								|| otherGroup && (afterHand != hand || !afterHand.has(ModCoreDataComponents.LINKED_STORAGE_ENDPOINT))
								|| !otherGroup && !afterHand.is(input ? Items.BUCKET : Items.WATER_BUCKET)) {
							throw RegressionActionFailure.assertion(
									"Pump did not transfer 1000 mB through held item: host=" + afterHost + ", held=" + afterHeld + ", item=" + afterHand);
						}
					});
				}
				return await(future);
			}
		};
	}
}
