package net.p3pp3rf1y.devclientautomation.regression.actions;

import com.google.gson.JsonObject;
import com.simibubi.create.content.contraptions.ControlledContraptionEntity;
import com.simibubi.create.content.contraptions.bearing.MechanicalBearingBlockEntity;

import java.util.Set;
import java.util.concurrent.CompletableFuture;

public final class RotateCreateTankAction extends TypedRegressionAction<RotateCreateTankAction.Arguments> {
	public record Arguments(String ref, int angle, int lift) {
	}
	public RotateCreateTankAction() {
		super("create.rotateTank", "1", Set.of(CLIENT_CAPABILITY, "sophisticatedstoragecreateintegration"));
	}
	@Override
	protected Arguments parseArguments(JsonObject args, String description) {
		requireOnly(args, Set.of("ref", "angle", "lift"), description);
		int angle = requireNonNegativeInt(args, "angle", description);
		if (!Set.of(0, 90, 180, 270).contains(angle))
			throw new IllegalArgumentException("Tank rotation must be a quarter turn on " + description);
		return new Arguments(RegressionValueStore.requireName(requireString(args, "ref", description)), angle,
				optionalNonNegativeInt(args, "lift", 0, description));
	}
	@Override
	protected RegressionValueContract values(Arguments args) {
		return RegressionValueContract.consuming(args.ref(), RegressionValueTypes.MOUNTED_TANK);
	}
	@Override
	protected RegressionActionExecution start(RegressionExecutionContext context, Arguments args) {
		return new TickRegressionActionExecution(context) {
			private CompletableFuture<Void> future;
			@Override
			public RegressionActionProgress tick() {
				if (future == null)
					future = context.onServer(player -> {
						MountedTankHandle handle = context.values().require(args.ref(), MountedTankHandle.class);
						if (!(handle.requireServer(player) instanceof ControlledContraptionEntity entity))
							throw RegressionActionFailure.infrastructure("Tank rotation requires a bearing contraption");
						if (!(player.serverLevel().getBlockEntity(handle.rig().bearing()) instanceof MechanicalBearingBlockEntity bearing))
							throw RegressionActionFailure.infrastructure("Bearing missing");
						bearing.setAngle(args.angle());
						bearing.sendData();
						entity.setAngle(args.angle());
						if (args.lift() > 0)
							entity.setPos(entity.getX(), entity.getY() + args.lift(), entity.getZ());
					});
				return await(future);
			}
		};
	}
}
