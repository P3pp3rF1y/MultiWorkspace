package net.p3pp3rf1y.devclientautomation.regression.actions;

import com.google.gson.JsonObject;
import com.simibubi.create.AllBlocks;
import com.simibubi.create.content.contraptions.actors.psi.PortableFluidInterfaceBlockEntity;
import net.minecraft.core.BlockPos;

import java.util.Set;
import java.util.concurrent.CompletableFuture;

public final class ConnectTankFluidInterfaceAction extends TypedRegressionAction<String> {

	public ConnectTankFluidInterfaceAction() {
		super("fixture.create.connectTankInterface", "1", Set.of(CLIENT_CAPABILITY, "sophisticatedstoragecreateintegration"));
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
			private CompletableFuture<Boolean> future;
			private boolean prepared;
			private final long deadline = context.coordinatorTicks() + 100;

			@Override
			public RegressionActionProgress tick() {
				if (future == null) {
					future = context.onServerResult(player -> {
						BlockPos pos = context.target().south(2);
						if (!prepared) {
							context.journal().recordBlock(player.serverLevel(), pos);
							player.serverLevel().setBlock(pos, AllBlocks.PORTABLE_FLUID_INTERFACE.getDefaultState(), 3);
							prepared = true;
							if (!(player.serverLevel().getBlockEntity(pos) instanceof PortableFluidInterfaceBlockEntity port))
								throw RegressionActionFailure.infrastructure("Portable fluid interface was not created");
							port.startTransferringTo(context.values().require(ref, MountedTankHandle.class).requireServer(player).getContraption(), 1);
						}
						return player.serverLevel().getBlockEntity(pos) instanceof PortableFluidInterfaceBlockEntity port && port.canTransfer();
					});
				}
				if (!future.isDone())
					return RegressionActionProgress.WAITING;
				if (future.isCompletedExceptionally())
					return await(future.thenAccept(ignored -> {
					}));
				if (future.join())
					return RegressionActionProgress.PASSED;
				future = null;
				return context.coordinatorTicks() > deadline ? failAssertion("Portable fluid interface did not connect") : RegressionActionProgress.WAITING;
			}
		};
	}
}
