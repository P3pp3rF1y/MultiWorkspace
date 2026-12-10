package net.p3pp3rf1y.devclientautomation.regression.actions;

import com.google.gson.JsonObject;
import net.minecraft.commands.arguments.EntityAnchorArgument;
import net.minecraft.core.BlockPos;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

import javax.annotation.Nullable;

import java.util.Set;
import java.util.concurrent.CompletableFuture;

/** Sneaking while filling would place the water beside the target. */
public final class UseWaterBucketAtTargetAction extends TypedRegressionAction<UseWaterBucketAtTargetAction.Arguments> {

	public record Arguments(int x, int y, int z, boolean drain) {
	}

	public UseWaterBucketAtTargetAction() {
		super("player.useWaterBucketAtTarget", "1", Set.of(CLIENT_CAPABILITY));
	}

	@Override
	protected Arguments parseArguments(JsonObject args, String description) {
		requireOnly(args, Set.of("offset", "drain"), description);
		JsonObject position = new JsonObject();
		if (args.has("offset")) {
			position.add("offset", args.get("offset"));
		}
		var offset = new PlaceHeldBlockAction().parseArguments(position, description);
		return new Arguments(offset.x(), offset.y(), offset.z(), optionalBoolean(args, "drain", false, description));
	}

	@Override
	protected RegressionActionExecution start(RegressionExecutionContext context, Arguments arguments) {
		return new TickRegressionActionExecution(context) {
			private final BlockPos target = context.target().offset(arguments.x(), arguments.y(), arguments.z());
			private final Vec3 aim = Vec3.atCenterOf(target);
			@Nullable
			private CompletableFuture<Void> probe;
			private int deadline = -1;
			private boolean ready;
			@Nullable
			private InteractionResult itemUse;
			private boolean serverExchanged;

			@Override
			public RegressionActionProgress tick() {
				var minecraft = context.minecraft();
				var player = minecraft.player;
				var before = arguments.drain() ? Items.BUCKET : Items.WATER_BUCKET;
				var after = arguments.drain() ? Items.WATER_BUCKET : Items.BUCKET;
				if (deadline < 0) {
					deadline = player.tickCount + 100;
				}
				if (player.tickCount >= deadline) {
					minecraft.options.keyShift.setDown(false);
					return failAssertion("Bucket use did not converge at " + target + " (itemUse=" + itemUse + ", held=" + player.getMainHandItem() + ")");
				}
				if (itemUse == null) {
					minecraft.options.keyShift.setDown(arguments.drain());
					player.lookAt(EntityAnchorArgument.Anchor.EYES, aim);
					if (minecraft.gameMode == null || !player.getMainHandItem().is(before) || !(minecraft.hitResult instanceof BlockHitResult hit)
							|| !hit.getBlockPos().equals(target)) {
						return RegressionActionProgress.WAITING;
					}
				}
				if (probe == null) {
					boolean usedBucket = itemUse != null;
					probe = context.onServer(serverPlayer -> {
						if (usedBucket) {
							serverExchanged = serverPlayer.getMainHandItem().is(after);
							return;
						}
						ready = serverPlayer.isShiftKeyDown() == arguments.drain() && serverPlayer.getMainHandItem().is(before)
								&& serverPlayer.pick(serverPlayer.blockInteractionRange(), 0, arguments.drain()) instanceof BlockHitResult hit
								&& hit.getBlockPos().equals(target);
						if (ready) {
							for (BlockPos pos : BlockPos.betweenClosed(target.offset(-1, 0, -1), target.offset(1, 1, 1))) {
								context.journal().recordBlock(serverPlayer.level(), pos);
							}
						}
					});
				}
				RegressionActionProgress result = await(probe);
				if (result != RegressionActionProgress.PASSED) {
					if (result == RegressionActionProgress.FAILED) {
						minecraft.options.keyShift.setDown(false);
					}
					return result;
				}
				probe = null;
				if (itemUse == null && ready) {
					// The packed chest rejects block interaction. Use the held item through vanilla's item-use path.
					itemUse = minecraft.gameMode.useItem(player, InteractionHand.MAIN_HAND);
				}
				if (serverExchanged && player.getMainHandItem().is(after)) {
					minecraft.options.keyShift.setDown(false);
					return RegressionActionProgress.PASSED;
				}
				return RegressionActionProgress.WAITING;
			}
		};
	}
}
