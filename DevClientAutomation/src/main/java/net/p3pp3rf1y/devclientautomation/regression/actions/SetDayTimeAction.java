package net.p3pp3rf1y.devclientautomation.regression.actions;

import com.google.gson.JsonObject;

import javax.annotation.Nullable;

import java.util.Set;
import java.util.concurrent.CompletableFuture;

public final class SetDayTimeAction extends TypedRegressionAction<SetDayTimeAction.Arguments> {
	public record Arguments(int time) {
	}

	public SetDayTimeAction() {
		super("fixture.world.setDayTime", "1", Set.of(CLIENT_CAPABILITY));
	}

	@Override
	protected Arguments parseArguments(JsonObject args, String description) {
		requireOnly(args, Set.of("time"), description);
		return new Arguments(optionalNonNegativeInt(args, "time", 13000, description));
	}

	@Override
	protected RegressionActionExecution start(RegressionExecutionContext context, Arguments args) {
		return new TickRegressionActionExecution(context) {
			@Nullable
			private CompletableFuture<Void> future;

			@Override
			public RegressionActionProgress tick() {
				if (future == null) {
					future = context.onServer(player -> {
						context.journal().recordDayTime(player.serverLevel());
						player.serverLevel().setDayTime(args.time());
					});
				}
				return await(future);
			}
		};
	}
}
