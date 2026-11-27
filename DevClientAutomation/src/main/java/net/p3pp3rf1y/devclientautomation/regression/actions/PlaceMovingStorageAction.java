package net.p3pp3rf1y.devclientautomation.regression.actions;

import com.google.gson.JsonObject;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.DispenserBlockEntity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.p3pp3rf1y.sophisticatedcore.util.NBTHelper;
import net.p3pp3rf1y.sophisticatedstorage.block.StorageWrapper;
import net.p3pp3rf1y.sophisticatedstorageinmotion.entity.IMovingStorageEntity;
import net.p3pp3rf1y.sophisticatedstorageinmotion.item.MovingStorageItem;

import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

public final class PlaceMovingStorageAction extends TypedRegressionAction<PlaceMovingStorageAction.Arguments> {
	public record Arguments(String kind, boolean dispenser, boolean accepted, String saveAs) {
	}
	private record PlacementState(boolean ready, MovingStorageEntityHandle handle, int entities, int remaining) {
	}
	public PlaceMovingStorageAction() {
		super("player.placeMovingStorage", "1", Set.of(CLIENT_CAPABILITY, "sophisticatedstorageinmotion"));
	}
	@Override
	protected Arguments parseArguments(JsonObject args, String description) {
		requireOnly(args, Set.of("kind", "dispenser", "accepted", "saveAs"), description);
		String kind = requireString(args, "kind", description);
		boolean accepted = optionalBoolean(args, "accepted", true, description);
		if (!Set.of("boat", "minecart").contains(kind))
			throw new IllegalArgumentException("Invalid vehicle on " + description);
		if (!accepted && args.has("saveAs"))
			throw new IllegalArgumentException("Rejected placement cannot produce a handle");
		return new Arguments(kind, optionalBoolean(args, "dispenser", false, description), accepted,
				accepted ? RegressionValueStore.requireName(requireString(args, "saveAs", description)) : "");
	}
	@Override
	protected RegressionValueContract values(Arguments args) {
		return args.accepted() ? RegressionValueContract.producing(args.saveAs(), RegressionValueTypes.MOVING_STORAGE) : RegressionValueContract.EMPTY;
	}
	@Override
	protected RegressionActionExecution start(RegressionExecutionContext context, Arguments args) {
		return new TickRegressionActionExecution(context) {
			private CompletableFuture<UUID> before;
			private CompletableFuture<Long> activation;
			private CompletableFuture<PlacementState> after;
			private int deadline = -1;
			@Override
			public RegressionActionProgress tick() {
				if (before == null) {
					deadline = context.coordinatorTicks() + 120;
					before = context.onServerResult(player -> {
						ItemStack input = args.dispenser()
								? ((DispenserBlockEntity) player.serverLevel().getBlockEntity(context.target().west())).getItem(0)
								: player.getMainHandItem();
						UUID storageId = Objects.requireNonNull(
								NBTHelper.getUniqueId(MovingStorageItem.getStorageItem(input), StorageWrapper.UUID_TAG).orElse(null),
								"Placement requires a journal-owned storage identity");
						context.journal().recordPendingStorageSpawn(player.serverLevel(),
								new ResourceLocation("sophisticatedstorageinmotion", "storage_" + args.kind()), storageId);
						return storageId;
					});
				}
				RegressionActionProgress progress = await(before.thenAccept(ignored -> {
				}));
				if (progress != RegressionActionProgress.PASSED)
					return progress;
				if (activation == null) {
					if (args.dispenser()) {
						activation = context.onServerResult(player -> {
							BlockPos power = context.target().west().above();
							context.journal().recordBlock(player.serverLevel(), power);
							player.serverLevel().setBlockAndUpdate(power, Blocks.REDSTONE_BLOCK.defaultBlockState());
							return player.serverLevel().getGameTime();
						});
					} else {
						InteractionResult result;
						if (args.kind().equals("minecart")) {
							result = context.minecraft().gameMode.useItemOn(context.minecraft().player, InteractionHand.MAIN_HAND,
									new BlockHitResult(Vec3.atCenterOf(context.target()), Direction.UP, context.target(), false));
						} else {
							Vec3 delta = Vec3.atCenterOf(context.target().below()).subtract(context.minecraft().player.getEyePosition());
							context.minecraft().player.setYRot((float) Math.toDegrees(Math.atan2(-delta.x, delta.z)));
							context.minecraft().player.setXRot((float) -Math.toDegrees(Math.atan2(delta.y, Math.sqrt(delta.x * delta.x + delta.z * delta.z))));
							result = context.minecraft().gameMode.useItem(context.minecraft().player, InteractionHand.MAIN_HAND);
						}
						if (!args.accepted() && result != InteractionResult.FAIL)
							return failAssertion("Rejected placement did not report client item-use failure: " + result);
						activation = context.onServerResult(player -> player.serverLevel().getGameTime());
					}
				}
				progress = await(activation.thenAccept(ignored -> {
				}));
				if (progress != RegressionActionProgress.PASSED)
					return progress;
				if (after == null)
					after = context.onServerResult(player -> {
						List<Entity> created = player.serverLevel().getEntities(player, new AABB(context.target()).inflate(4),
								entity -> entity instanceof IMovingStorageEntity moving
										&& before.join().equals(NBTHelper.getUniqueId(moving.getStorageItem(), StorageWrapper.UUID_TAG).orElse(null)));
						for (Entity entity : created)
							context.journal().recordCreatedEntity(entity);
						ItemStack remaining = args.dispenser()
								? ((DispenserBlockEntity) player.serverLevel().getBlockEntity(context.target().west())).getItem(0)
								: player.getMainHandItem();
						boolean operationFinished = player.serverLevel().getGameTime() > activation.join();
						if (args.dispenser())
							operationFinished &= !player.serverLevel().getBlockTicks().hasScheduledTick(context.target().west(), Blocks.DISPENSER)
									&& !player.serverLevel().getBlockTicks().willTickThisTick(context.target().west(), Blocks.DISPENSER);
						boolean ready = operationFinished && created.size() == (args.accepted() ? 1 : 0) && remaining.getCount() == (args.accepted() ? 0 : 1);
						if (ready)
							context.journal().completeStorageSpawn(before.join());
						return new PlacementState(ready, created.isEmpty() ? null : MovingStorageEntityHandle.of(created.get(0)), created.size(),
								remaining.getCount());
					});
				progress = await(after.thenAccept(ignored -> {
				}));
				if (progress != RegressionActionProgress.PASSED)
					return progress;
				PlacementState state = after.join();
				if (!state.ready()) {
					after = null;
					return context.coordinatorTicks() >= deadline
							? failAssertion("Placement did not complete: entities=" + state.entities() + ", remaining=" + state.remaining())
							: RegressionActionProgress.WAITING;
				}
				if (args.accepted())
					context.values().put(args.saveAs(), MovingStorageEntityHandle.class, state.handle());
				return RegressionActionProgress.PASSED;
			}
		};
	}
}
