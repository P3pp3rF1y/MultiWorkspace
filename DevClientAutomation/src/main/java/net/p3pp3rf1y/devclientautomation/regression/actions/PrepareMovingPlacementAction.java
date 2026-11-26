package net.p3pp3rf1y.devclientautomation.regression.actions;

import com.google.gson.JsonObject;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.DispenserBlock;
import net.minecraft.world.level.block.entity.DispenserBlockEntity;

import java.util.Set;
import java.util.concurrent.CompletableFuture;

public final class PrepareMovingPlacementAction extends TypedRegressionAction<PrepareMovingPlacementAction.Arguments> {
	public record Arguments(String kind, boolean dispenser) {
	}
	public PrepareMovingPlacementAction() {
		super("fixture.moving.placement", "1", Set.of(CLIENT_CAPABILITY, "sophisticatedstorageinmotion"));
	}
	@Override
	protected Arguments parseArguments(JsonObject args, String description) {
		requireOnly(args, Set.of("kind", "dispenser"), description);
		String kind = requireString(args, "kind", description);
		if (!Set.of("boat", "minecart").contains(kind))
			throw new IllegalArgumentException("Invalid vehicle on " + description);
		return new Arguments(kind, optionalBoolean(args, "dispenser", false, description));
	}
	@Override
	protected RegressionActionExecution start(RegressionExecutionContext context, Arguments args) {
		return new TickRegressionActionExecution(context) {
			private CompletableFuture<Void> future;
			@Override
			public RegressionActionProgress tick() {
				if (future == null)
					future = context.onServer(player -> {
						ServerLevel level = player.serverLevel();
						BlockPos target = context.target();
						context.journal().recordBlock(level, target);
						if (args.kind().equals("minecart"))
							level.setBlockAndUpdate(target, Blocks.RAIL.defaultBlockState());
						if (args.dispenser()) {
							BlockPos dispenser = target.west();
							context.journal().recordBlock(level, dispenser);
							if (args.kind().equals("boat")) {
								for (Direction direction : new Direction[]{Direction.NORTH, Direction.SOUTH, Direction.EAST}) {
									BlockPos wall = target.relative(direction);
									context.journal().recordBlock(level, wall);
									level.setBlockAndUpdate(wall, Blocks.GLASS.defaultBlockState());
								}
								level.setBlockAndUpdate(target, Blocks.WATER.defaultBlockState());
							}
							level.setBlockAndUpdate(dispenser, Blocks.DISPENSER.defaultBlockState().setValue(DispenserBlock.FACING, Direction.EAST));
							((DispenserBlockEntity) level.getBlockEntity(dispenser)).setItem(0, player.getMainHandItem().copy());
							player.getMainHandItem().setCount(0);
							player.inventoryMenu.sendAllDataToRemote();
						}
					});
				return await(future);
			}
		};
	}
}
