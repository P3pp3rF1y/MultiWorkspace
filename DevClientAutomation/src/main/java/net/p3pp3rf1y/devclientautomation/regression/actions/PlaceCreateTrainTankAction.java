package net.p3pp3rf1y.devclientautomation.regression.actions;

import com.google.gson.JsonObject;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.p3pp3rf1y.sophisticatedstorage.block.TankBlockEntity;
import net.p3pp3rf1y.sophisticatedstorage.init.ModDataComponents;
import net.p3pp3rf1y.sophisticatedstorage.item.TankBlockItem;

import java.util.Set;
import java.util.concurrent.CompletableFuture;

public final class PlaceCreateTrainTankAction extends TypedRegressionAction<PlaceCreateTrainTankAction.Arguments> {
	public record Arguments(String ref, String saveAs) {
	}

	public PlaceCreateTrainTankAction() {
		super("fixture.create.placeTrainTank", "1", Set.of(CLIENT_CAPABILITY, "sophisticatedstoragecreateintegration"));
	}

	@Override
	protected Arguments parseArguments(JsonObject args, String description) {
		requireOnly(args, Set.of("ref", "saveAs"), description);
		return new Arguments(RegressionValueStore.requireName(requireString(args, "ref", description)),
				RegressionValueStore.requireName(requireString(args, "saveAs", description)));
	}

	@Override
	protected RegressionValueContract values(Arguments args) {
		return RegressionValueContract.consuming(args.ref(), RegressionValueTypes.TRAIN_RIG)
				.and(RegressionValueContract.producing(args.saveAs(), RegressionValueTypes.TANK_RIG));
	}

	@Override
	protected RegressionActionExecution start(RegressionExecutionContext context, Arguments args) {
		CreateTrainRig rig = context.values().require(args.ref(), CreateTrainRig.class);
		return new TickRegressionActionExecution(context) {
			private CompletableFuture<CreateTankRig> future;

			@Override
			public RegressionActionProgress tick() {
				if (future == null) {
					future = context.onServerResult(player -> {
						ItemStack held = player.getMainHandItem();
						if (!(held.getItem() instanceof TankBlockItem tankItem) || held.getOrDefault(ModDataComponents.TANK_HEIGHT, 1) != 1) {
							throw RegressionActionFailure.infrastructure("Hold a single tank item to add it to the Create train fixture");
						}
						BlockPos tankPos = rig.bogey().east();
						ServerLevel level = rig.requireCargoSpace(player, tankPos);
						context.journal().recordBlock(level, tankPos);
						BlockHitResult hit = new BlockHitResult(Vec3.atCenterOf(rig.bogey()).add(0.5, 0, 0), Direction.EAST, rig.bogey(), false);
						if (!tankItem.place(new BlockPlaceContext(player, InteractionHand.MAIN_HAND, held, hit)).consumesAction()
								|| !(level.getBlockEntity(tankPos) instanceof TankBlockEntity tank) || tank.getHeight() != 1) {
							throw RegressionActionFailure.infrastructure("Expected one placed tank at " + tankPos);
						}
						return new CreateTankRig(rig.dimension(), rig.station(), tankPos, 1, 1, "y", tank.getStorageWrapper().getContentsUuid().orElseThrow());
					});
				}
				if (!future.isDone()) {
					return RegressionActionProgress.WAITING;
				}
				context.values().put(args.saveAs(), CreateTankRig.class, future.join());
				return RegressionActionProgress.PASSED;
			}
		};
	}
}
