package net.p3pp3rf1y.devclientautomation.regression.actions;

import com.google.gson.JsonObject;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;

public final class UseTargetBlockAction extends TypedRegressionAction<UseTargetBlockAction.Arguments> {
	public record Arguments() {
	}

	public UseTargetBlockAction() {
		super("player.useTargetBlock", "1", Set.of("minecraft:client"));
	}

	@Override
	protected Arguments parseArguments(JsonObject args, String description) {
		requireNoArguments(args, description);
		return new Arguments();
	}

	@Override
	protected RegressionActionExecution start(RegressionExecutionContext context, Arguments arguments) {
		return new Execution(context);
	}

	private static final class Execution extends TickRegressionActionExecution {
		private int deadline;
		private CompletableFuture<Void> snapshot;

		private Execution(RegressionExecutionContext context) {
			super(context);
		}

		@Override
		public RegressionActionProgress tick() {
			Minecraft minecraft = context.minecraft();
			if (deadline == 0) {
				deadline = minecraft.player.tickCount + 100;
			}
			BlockPos target = context.target();
			boolean peerReady = !context.isPeerClient()
					|| (minecraft.player.isWithinBlockInteractionRange(target, 0) && !minecraft.level.getBlockState(target).isAir());
			if (minecraft.player.getMainHandItem().isEmpty() && peerReady) {
				if (!context.isPeerClient() && snapshot == null) {
					snapshot = context.onServer(player -> context.journal().recordBlock(player.level(), context.target()));
					return RegressionActionProgress.WAITING;
				}
				if (snapshot != null) {
					RegressionActionProgress snapped = await(snapshot);
					if (snapped != RegressionActionProgress.PASSED) {
						return snapped;
					}
				}
				context.putDiagnostic("clientDistance", minecraft.player.position().distanceTo(Vec3.atCenterOf(target)));
				InteractionResult use = minecraft.gameMode.useItemOn(minecraft.player, InteractionHand.MAIN_HAND,
						new BlockHitResult(Vec3.atCenterOf(target), Direction.UP, target, false));
				if (context.isPeerClient()) {
					observe(Map.of("consumedInteraction", true), Map.of("consumedInteraction", use.consumesAction()));
					if (!use.consumesAction()) {
						return fail("Guest client did not accept the placed backpack interaction");
					}
				}
				return RegressionActionProgress.PASSED;
			}
			if (minecraft.player.tickCount >= deadline) {
				return fail(context.isPeerClient()
						? "The placed backpack did not become visible and reachable to the guest with an empty hand"
						: "Client hand did not become empty before target-block use");
			}
			return RegressionActionProgress.WAITING;
		}
	}
}
