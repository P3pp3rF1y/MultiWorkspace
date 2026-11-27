package net.p3pp3rf1y.devclientautomation.regression.actions;

import com.google.gson.JsonObject;
import com.simibubi.create.AllBlocks;
import com.simibubi.create.content.contraptions.bearing.BearingBlock;
import com.simibubi.create.content.contraptions.glue.SuperGlueEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Blocks;
import net.p3pp3rf1y.sophisticatedstorage.block.TankBlockEntity;

import java.util.Set;
import java.util.concurrent.CompletableFuture;

public final class PrepareCreateTankRigAction extends TypedRegressionAction<PrepareCreateTankRigAction.Arguments> {
	public record Arguments(String saveAs, int mask, String axis) {
	}
	public PrepareCreateTankRigAction() {
		super("fixture.create.tankRig", "1", Set.of(CLIENT_CAPABILITY, "sophisticatedstoragecreateintegration"));
	}
	@Override
	protected Arguments parseArguments(JsonObject args, String description) {
		requireOnly(args, Set.of("saveAs", "mask", "axis"), description);
		String axis = requireString(args, "axis", description);
		int mask = requirePositiveInt(args, "mask", description);
		if (!Set.of("x", "y", "z").contains(axis) || mask > 31)
			throw new IllegalArgumentException("Invalid tank rig axis or mask on " + description);
		return new Arguments(RegressionValueStore.requireName(requireString(args, "saveAs", description)), mask, axis);
	}
	@Override
	protected RegressionValueContract values(Arguments args) {
		return RegressionValueContract.producing(args.saveAs(), RegressionValueTypes.TANK_RIG);
	}
	@Override
	protected RegressionActionExecution start(RegressionExecutionContext context, Arguments args) {
		return new TickRegressionActionExecution(context) {
			private CompletableFuture<Void> future;
			@Override
			public RegressionActionProgress tick() {
				if (future == null)
					future = context.onServer(player -> {
						BlockPos source = context.target();
						if (!(player.serverLevel().getBlockEntity(source) instanceof TankBlockEntity tank))
							throw RegressionActionFailure.infrastructure("Place the tank column before preparing its bearing");
						int height = tank.getHeight();
						if (args.mask() >= 1 << height)
							throw RegressionActionFailure.infrastructure("Mask selects a segment above the column");
						BlockPos spine = source.east();
						Direction facing = switch (args.axis()) {
							case "x" -> Direction.WEST;
							case "z" -> Direction.SOUTH;
							default -> Direction.DOWN;
						};
						BlockPos bearing = args.axis().equals("y") ? spine.above(height) : spine.relative(facing.getOpposite());
						for (int i = 0; i < height; i++) {
							context.journal().recordBlock(player.serverLevel(), source.above(i));
							context.journal().recordBlock(player.serverLevel(), spine.above(i));
							player.serverLevel().setBlock(spine.above(i), Blocks.OAK_PLANKS.defaultBlockState(), 3);
							if (i > 0)
								glue(context, player.serverLevel(), spine.above(i - 1), spine.above(i));
							if ((args.mask() & 1 << i) != 0)
								glue(context, player.serverLevel(), source.above(i), spine.above(i));
						}
						context.journal().recordBlock(player.serverLevel(), bearing);
						player.serverLevel().setBlock(bearing, AllBlocks.MECHANICAL_BEARING.getDefaultState().setValue(BearingBlock.FACING, facing), 3);
						context.values().put(args.saveAs(), CreateTankRig.class, new CreateTankRig(player.level().dimension(), bearing, source, height,
								args.mask(), args.axis(), tank.getStorageWrapper().getContentsUuid().orElseThrow()));
					});
				return await(future);
			}
		};
	}
	private static void glue(RegressionExecutionContext context, ServerLevel level, BlockPos first, BlockPos second) {
		SuperGlueEntity glue = new SuperGlueEntity(level, SuperGlueEntity.span(first, second));
		context.journal().recordCreatedEntity(glue);
		if (!level.addFreshEntity(glue))
			throw RegressionActionFailure.infrastructure("Failed to spawn fixture glue");
	}
}
