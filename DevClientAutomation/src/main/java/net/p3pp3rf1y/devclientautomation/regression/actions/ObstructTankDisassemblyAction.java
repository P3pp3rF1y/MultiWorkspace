package net.p3pp3rf1y.devclientautomation.regression.actions;

import com.google.gson.JsonObject;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Blocks;

import java.util.Set;
import java.util.concurrent.CompletableFuture;

public final class ObstructTankDisassemblyAction extends TypedRegressionAction<String> {
	public ObstructTankDisassemblyAction() {
		super("fixture.create.obstructTank", "1", Set.of(CLIENT_CAPABILITY, "sophisticatedstoragecreateintegration"));
	}
	@Override
	protected String parseArguments(JsonObject args, String description) {
		requireOnly(args, Set.of("ref"), description);
		return RegressionValueStore.requireName(requireString(args, "ref", description));
	}
	@Override
	protected RegressionValueContract values(String ref) {
		return RegressionValueContract.consuming(ref, RegressionValueTypes.MOUNTED_TANK);
	}
	@Override
	protected RegressionActionExecution start(RegressionExecutionContext context, String ref) {
		return new TickRegressionActionExecution(context) {
			private CompletableFuture<Void> future;
			@Override
			public RegressionActionProgress tick() {
				if (future == null)
					future = context.onServer(player -> {
						MountedTankHandle handle = context.values().require(ref, MountedTankHandle.class);
						handle.requireServer(player);
						BlockPos pos = handle.rig().source();
						context.journal().recordBlock(player.serverLevel(), pos);
						player.serverLevel().setBlock(pos, Blocks.BEDROCK.defaultBlockState(), 3);
					});
				return await(future);
			}
		};
	}
}
