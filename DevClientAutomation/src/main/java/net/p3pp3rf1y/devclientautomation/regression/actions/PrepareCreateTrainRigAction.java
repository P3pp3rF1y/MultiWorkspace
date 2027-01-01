package net.p3pp3rf1y.devclientautomation.regression.actions;

import com.google.gson.JsonObject;
import com.simibubi.create.AllBlocks;
import com.simibubi.create.content.contraptions.AbstractContraptionEntity;
import com.simibubi.create.content.contraptions.actors.trainControls.ControlsBlock;
import com.simibubi.create.content.contraptions.glue.SuperGlueEntity;
import com.simibubi.create.content.trains.station.StationBlockEntity;
import com.simibubi.create.content.trains.track.ITrackBlock;
import com.simibubi.create.content.trains.track.TrackBlock;
import com.simibubi.create.content.trains.track.TrackShape;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.UUIDUtil;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.p3pp3rf1y.devclientautomation.compat.create.CreateTrainRegressionCompat;

import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

public final class PrepareCreateTrainRigAction extends TypedRegressionAction<PrepareCreateTrainRigAction.Arguments> {
	private static final BlockPos TRACK_TARGET = new BlockPos(0, 0, -2);

	public record Arguments(String saveAs) {
	}

	public PrepareCreateTrainRigAction() {
		super("fixture.create.trainRig", "1", Set.of(CLIENT_CAPABILITY, "create"));
	}

	@Override
	protected Arguments parseArguments(JsonObject args, String description) {
		requireOnly(args, Set.of("saveAs"), description);
		return new Arguments(RegressionValueStore.requireName(requireString(args, "saveAs", description)));
	}

	@Override
	protected RegressionValueContract values(Arguments args) {
		return RegressionValueContract.producing(args.saveAs(), RegressionValueTypes.TRAIN_RIG);
	}

	@Override
	protected RegressionActionExecution start(RegressionExecutionContext context, Arguments args) {
		return new TickRegressionActionExecution(context) {
			private CompletableFuture<CreateTrainRig> preparation;

			@Override
			public RegressionActionProgress tick() {
				if (preparation == null) {
					preparation = context.onServerResult(player -> prepare(context, player));
				}
				if (!preparation.isDone()) {
					return RegressionActionProgress.WAITING;
				}
				context.values().put(args.saveAs(), CreateTrainRig.class, preparation.join());
				return RegressionActionProgress.PASSED;
			}
		};
	}

	private static CreateTrainRig prepare(RegressionExecutionContext context, ServerPlayer player) {
		ServerLevel level = player.level();
		BlockPos rail = context.standingPosition().offset(-1, 0, -2);
		BlockPos stationPos = rail.subtract(TRACK_TARGET);
		BlockPos bogeyRail = rail.east();
		BlockPos bogey = bogeyRail.above();
		BlockPos controls = bogey.above();
		checkClear(level, rail);

		RegressionMutationJournal journal = context.journal();
		CompoundTag resource = new CompoundTag();
		resource.store("owner", UUIDUtil.CODEC, player.getUUID());
		UUID resourceId = journal.recordExternalResource(CreateTrainRegressionCompat.TYPE, resource);
		for (BlockPos pos : new BlockPos[]{stationPos, bogey, controls}) {
			journal.recordBlock(level, pos);
		}
		for (int x = -2; x <= 5; x++) {
			BlockPos pos = rail.east(x);
			journal.recordBlock(level, pos);
			journal.recordBlock(level, pos.below());
		}
		BlockState trackState = AllBlocks.TRACK.getDefaultState().setValue(TrackBlock.SHAPE, TrackShape.XO);
		for (int x = -2; x <= 5; x++) {
			BlockPos pos = rail.east(x);
			level.setBlock(pos.below(), Blocks.STONE.defaultBlockState(), Block.UPDATE_ALL);
			level.setBlock(pos, trackState, Block.UPDATE_ALL);
		}
		level.setBlock(stationPos, AllBlocks.TRACK_STATION.getDefaultState(), Block.UPDATE_ALL);
		StationBlockEntity station = CreateTrainRig.requireStation(level, stationPos);
		CompoundTag target = new CompoundTag();
		target.store("TargetTrack", BlockPos.CODEC, TRACK_TARGET);
		target.putBoolean("TargetDirection", true);
		station.edgePoint.read(target, level.registryAccess(), false);
		station.setChanged();

		level.setBlock(bogey, AllBlocks.TRACK.get().getBogeyAnchor(level, bogeyRail, trackState), Block.UPDATE_ALL);
		level.setBlock(controls, AllBlocks.TRAIN_CONTROLS.getDefaultState().setValue(ControlsBlock.FACING, Direction.EAST), Block.UPDATE_ALL);
		SuperGlueEntity glue = new SuperGlueEntity(level, SuperGlueEntity.span(bogey, controls));
		journal.recordCreatedEntity(glue);
		if (!level.addFreshEntity(glue)) {
			throw RegressionActionFailure.infrastructure("Could not add Create train fixture controls glue");
		}
		return new CreateTrainRig(level.dimension(), stationPos, bogey, resourceId);
	}

	private static void checkClear(ServerLevel level, BlockPos rail) {
		for (BlockPos pos : BlockPos.betweenClosed(rail.offset(-3, -1, -1), rail.offset(6, 3, 3))) {
			if (!level.hasChunkAt(pos) || level.getBlockState(pos).getBlock() instanceof ITrackBlock || pos.getY() >= rail.getY() && !level.isEmptyBlock(pos)) {
				throw RegressionActionFailure.infrastructure("Create station fixture requires clear, loaded track space at " + pos);
			}
		}
		for (int x = -2; x <= 5; x++) {
			BlockPos pos = rail.east(x).below();
			if (!level.getBlockState(pos).is(Blocks.STONE) && !level.isEmptyBlock(pos)) {
				throw RegressionActionFailure.infrastructure("Create track fixture cannot replace occupied support at " + pos);
			}
		}
		AABB bounds = new AABB(Vec3.atLowerCornerOf(rail.offset(-3, 0, -1)), Vec3.atLowerCornerOf(rail.offset(7, 4, 4)));
		if (!level.getEntitiesOfClass(AbstractContraptionEntity.class, bounds).isEmpty()
				|| !level.getEntitiesOfClass(SuperGlueEntity.class, bounds).isEmpty()) {
			throw RegressionActionFailure.infrastructure("Create station fixture space already contains a contraption or glue");
		}
	}
}
