package net.p3pp3rf1y.devclientautomation.regression.actions;

import com.google.gson.JsonObject;

import java.util.Set;

public final class BindCreateTrainTankAction extends TypedRegressionAction<BindCreateTrainTankAction.Arguments> {
	public record Arguments(String ref, String tank, String saveAs) {
	}

	public BindCreateTrainTankAction() {
		super("create.bindTrainTank", "1", Set.of(CLIENT_CAPABILITY, "sophisticatedstoragecreateintegration"));
	}

	@Override
	protected Arguments parseArguments(JsonObject args, String description) {
		requireOnly(args, Set.of("ref", "tank", "saveAs"), description);
		return new Arguments(RegressionValueStore.requireName(requireString(args, "ref", description)),
				RegressionValueStore.requireName(requireString(args, "tank", description)),
				RegressionValueStore.requireName(requireString(args, "saveAs", description)));
	}

	@Override
	protected RegressionValueContract values(Arguments args) {
		return RegressionValueContract.consuming(args.ref(), RegressionValueTypes.CARRIAGE)
				.and(RegressionValueContract.consuming(args.tank(), RegressionValueTypes.TANK_RIG))
				.and(RegressionValueContract.producing(args.saveAs(), RegressionValueTypes.MOUNTED_TANK));
	}

	@Override
	protected RegressionActionExecution start(RegressionExecutionContext context, Arguments args) {
		return new TickRegressionActionExecution(context) {
			@Override
			public RegressionActionProgress tick() {
				CreateCarriageHandle carriage = context.values().require(args.ref(), CreateCarriageHandle.class);
				CreateTankRig tank = context.values().require(args.tank(), CreateTankRig.class);
				if (!carriage.dimension().equals(tank.dimension())) {
					return fail("Create carriage and prepared tank are in different dimensions");
				}
				context.values().put(args.saveAs(), MountedTankHandle.class, new MountedTankHandle(carriage.id(), tank));
				return RegressionActionProgress.PASSED;
			}
		};
	}
}
