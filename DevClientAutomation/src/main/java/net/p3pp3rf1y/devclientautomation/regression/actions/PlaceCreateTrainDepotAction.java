package net.p3pp3rf1y.devclientautomation.regression.actions;

import com.google.gson.JsonObject;
import com.simibubi.create.AllBlocks;
import com.simibubi.create.content.logistics.depot.DepotBlockEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;

import java.util.Set;
import java.util.concurrent.CompletableFuture;

public final class PlaceCreateTrainDepotAction extends TypedRegressionAction<PlaceCreateTrainDepotAction.Arguments> {
	public record Arguments(String ref, ResourceLocation item) {
	}

	public PlaceCreateTrainDepotAction() {
		super("fixture.create.placeTrainDepot", "1", Set.of(CLIENT_CAPABILITY, "create"));
	}

	@Override
	protected Arguments parseArguments(JsonObject args, String description) {
		requireOnly(args, Set.of("ref", "item"), description);
		return new Arguments(RegressionValueStore.requireName(requireString(args, "ref", description)),
				ResourceLocation.parse(requireString(args, "item", description)));
	}

	@Override
	protected RegressionValueContract values(Arguments args) {
		return RegressionValueContract.consuming(args.ref(), RegressionValueTypes.TRAIN_RIG);
	}

	@Override
	protected RegressionActionExecution start(RegressionExecutionContext context, Arguments args) {
		CreateTrainRig rig = context.values().require(args.ref(), CreateTrainRig.class);
		return new TickRegressionActionExecution(context) {
			private CompletableFuture<Void> future;

			@Override
			public RegressionActionProgress tick() {
				if (future == null) {
					future = context.onServer(player -> {
						ItemStack initial = new ItemStack(CarriageDepot.requireItem(args.item()));
						BlockPos depotPos = rig.bogey().west();
						ServerLevel level = rig.requireCargoSpace(player, depotPos);
						context.journal().recordBlock(level, depotPos);
						level.setBlock(depotPos, AllBlocks.DEPOT.getDefaultState(), Block.UPDATE_ALL);
						if (!(level.getBlockEntity(depotPos) instanceof DepotBlockEntity depot)) {
							throw RegressionActionFailure.infrastructure("Create train fixture depot block entity is missing at " + depotPos);
						}
						depot.setHeldItem(initial);
					});
				}
				return await(future);
			}
		};
	}
}
