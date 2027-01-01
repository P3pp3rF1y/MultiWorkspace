package net.p3pp3rf1y.devclientautomation.regression.actions;

import com.google.gson.JsonObject;
import com.simibubi.create.content.contraptions.MountedStorageManager;
import com.simibubi.create.content.trains.entity.CarriageContraptionEntity;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.fluids.capability.IFluidHandler;

import java.util.List;
import java.util.Set;
import java.util.concurrent.CompletableFuture;

public final class UpdateCarriageCargoAction extends TypedRegressionAction<UpdateCarriageCargoAction.Arguments> {
	public record Arguments(String ref, int amount, ResourceLocation item) {
	}

	public UpdateCarriageCargoAction() {
		super("fixture.create.updateCarriageCargo", "1", Set.of(CLIENT_CAPABILITY, "create"));
	}

	@Override
	protected Arguments parseArguments(JsonObject args, String description) {
		requireOnly(args, Set.of("ref", "amount", "item"), description);
		return new Arguments(RegressionValueStore.requireName(requireString(args, "ref", description)), requirePositiveInt(args, "amount", description),
				ResourceLocation.parse(requireString(args, "item", description)));
	}

	@Override
	protected RegressionValueContract values(Arguments args) {
		return RegressionValueContract.consuming(args.ref(), RegressionValueTypes.CARRIAGE);
	}

	@Override
	protected RegressionActionExecution start(RegressionExecutionContext context, Arguments args) {
		return new TickRegressionActionExecution(context) {
			private CompletableFuture<Void> future;

			@Override
			public RegressionActionProgress tick() {
				if (future == null) {
					CreateCarriageHandle handle = context.values().require(args.ref(), CreateCarriageHandle.class);
					future = context.onServer(player -> {
						CarriageContraptionEntity carriage = handle.requireServer(player);
						Item item = CarriageDepot.requireItem(args.item());
						MountedStorageManager manager = carriage.getContraption().getStorage();
						List<CarriageDepot> depots = CarriageDepot.find(manager);
						if (depots.size() != 1) {
							throw RegressionActionFailure.assertion("Expected one standard mounted depot on " + handle.id() + ", got " + depots.size());
						}
						CarriageDepot depot = depots.getFirst();
						if (depot.storage().getItem().is(item)) {
							throw RegressionActionFailure.infrastructure("Cargo update must change the depot item on " + handle.id());
						}
						IFluidHandler fluid = manager.getFluids();
						int available = fluid.drain(args.amount(), IFluidHandler.FluidAction.SIMULATE).getAmount();
						if (available != args.amount()) {
							throw RegressionActionFailure.assertion("Carriage " + handle.id() + " can drain " + available + ", expected " + args.amount());
						}
						int drained = fluid.drain(args.amount(), IFluidHandler.FluidAction.EXECUTE).getAmount();
						if (drained != args.amount()) {
							throw RegressionActionFailure.assertion("Carriage " + handle.id() + " drained " + drained + ", expected " + args.amount());
						}
						// Both changes occur in this server invocation, before Create's next storage tick.
						depot.storage().setItem(new ItemStack(item));
					});
				}
				return await(future);
			}
		};
	}
}
