package net.p3pp3rf1y.devclientautomation.regression.actions;

import com.google.gson.JsonObject;
import net.minecraft.core.Holder;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.clock.WorldClock;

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
						ServerLevel level = player.level();
						Holder<WorldClock> clock = level.dimensionType().defaultClock()
								.orElseThrow(() -> RegressionActionFailure.infrastructure("Sleeping bag fixtures require a dimension clock"));
						context.journal().recordDayTime(level, clock);
						level.clockManager().setTotalTicks(clock, args.time());
					});
				}
				return await(future);
			}
		};
	}
}
