package net.p3pp3rf1y.devclientautomation.regression.actions;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.protocol.game.ServerboundPlayerCommandPacket;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.p3pp3rf1y.sophisticatedstorage.init.ModDataComponents;

import javax.annotation.Nullable;

import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;

public final class PlaceHeldBlockAction extends TypedRegressionAction<PlaceHeldBlockAction.Arguments> {
	static final String OFFSET_ARGUMENT = "offset";
	private static final String SNEAKING_ARGUMENT = "sneaking";
	private static final String AWAIT_SERVER_ARGUMENT = "awaitServer";

	public record Arguments(int x, int y, int z, boolean sneaking, boolean awaitServer) {
	}

	public PlaceHeldBlockAction() {
		super("player.placeHeldBlock", "2", Set.of(CLIENT_CAPABILITY));
	}

	@Override
	protected Arguments parseArguments(JsonObject args, String description) {
		requireOnly(args, Set.of(OFFSET_ARGUMENT, SNEAKING_ARGUMENT, AWAIT_SERVER_ARGUMENT), description);
		boolean sneaking = optionalBoolean(args, SNEAKING_ARGUMENT, false, description);
		boolean awaitServer = optionalBoolean(args, AWAIT_SERVER_ARGUMENT, false, description);
		if (!args.has(OFFSET_ARGUMENT)) {
			return new Arguments(0, 0, 0, sneaking, awaitServer);
		}
		if (!args.get(OFFSET_ARGUMENT).isJsonArray() || args.getAsJsonArray(OFFSET_ARGUMENT).size() != 3) {
			throw new IllegalArgumentException("Argument offset on " + description + " must be an [x, y, z] array");
		}
		JsonArray offset = args.getAsJsonArray(OFFSET_ARGUMENT);
		int[] coordinates = new int[3];
		for (int i = 0; i < coordinates.length; i++) {
			if (!offset.get(i).isJsonPrimitive() || !offset.get(i).getAsJsonPrimitive().isNumber()) {
				throw new IllegalArgumentException("Argument offset on " + description + " must contain integers");
			}
			try {
				coordinates[i] = Integer.parseInt(offset.get(i).getAsString());
			} catch (NumberFormatException e) {
				throw new IllegalArgumentException("Argument offset on " + description + " must contain integers", e);
			}
		}
		return new Arguments(coordinates[0], coordinates[1], coordinates[2], sneaking, awaitServer);
	}

	@Override
	protected RegressionActionExecution start(RegressionExecutionContext context, Arguments arguments) {
		return new Execution(context, arguments);
	}

	private static final class Execution extends TickRegressionActionExecution {
		private static final int TIMEOUT_TICKS = 100;
		private int deadline = -1;
		@Nullable
		private CompletableFuture<Void> snapshotTarget;
		@Nullable
		private CompletableFuture<Void> serverCheck;
		@Nullable
		private Block expectedBlock;
		@Nullable
		private volatile BlockState observedState;
		private final Arguments arguments;
		private final BlockPos placement;

		private Execution(RegressionExecutionContext context, Arguments arguments) {
			super(context);
			this.arguments = arguments;
			this.placement = context.target().offset(arguments.x(), arguments.y(), arguments.z());
		}

		@Override
		public RegressionActionProgress tick() {
			Minecraft minecraft = context.minecraft();
			if (deadline < 0) {
				deadline = minecraft.player.tickCount + TIMEOUT_TICKS;
			}
			if (expectedBlock != null) {
				return awaitPlacement(minecraft.player.tickCount, expectedBlock);
			}
			if (minecraft.player.containerMenu != minecraft.player.inventoryMenu) {
				minecraft.player.closeContainer();
				return RegressionActionProgress.WAITING;
			}
			if (minecraft.player.blockPosition().equals(context.standingPosition()) && minecraft.player.onGround()
					&& !minecraft.player.getMainHandItem().isEmpty() && minecraft.gameMode != null) {
				if (snapshotTarget == null) {
					snapshotTarget = context.onServer(player -> {
						int height = player.getMainHandItem().getOrDefault(ModDataComponents.TANK_HEIGHT, 1);
						for (int index = 0; index < height; index++)
							context.journal().recordBlock(player.serverLevel(), placement.above(index));
					});
					return RegressionActionProgress.WAITING;
				}
				RegressionActionProgress snapshot = await(snapshotTarget);
				if (snapshot != RegressionActionProgress.PASSED) {
					return snapshot;
				}
				BlockItem placementItem = minecraft.player.getMainHandItem().getItem() instanceof BlockItem blockItem ? blockItem : null;
				if (arguments.awaitServer() && placementItem == null) {
					return fail("Server-verified placement requires a held block item");
				}
				BlockPos support = placement.below();
				String heldBefore = minecraft.player.getMainHandItem().toString();
				InteractionResult result;
				if (arguments.sneaking()) {
					minecraft.player.input.shiftKeyDown = true;
					minecraft.player.connection
							.send(new ServerboundPlayerCommandPacket(minecraft.player, ServerboundPlayerCommandPacket.Action.PRESS_SHIFT_KEY));
				}
				try {
					result = minecraft.gameMode.useItemOn(minecraft.player, InteractionHand.MAIN_HAND,
							new BlockHitResult(Vec3.atCenterOf(support), Direction.UP, support, false));
				} finally {
					if (arguments.sneaking()) {
						minecraft.player.input.shiftKeyDown = false;
						minecraft.player.connection
								.send(new ServerboundPlayerCommandPacket(minecraft.player, ServerboundPlayerCommandPacket.Action.RELEASE_SHIFT_KEY));
					}
				}
				observe(Map.of("heldBefore", heldBefore, "support", support.toString()),
						Map.of("interactionResult", result.toString(), "heldAfter", minecraft.player.getMainHandItem().toString()));
				if (arguments.awaitServer() && placementItem != null) {
					expectedBlock = placementItem.getBlock();
					deadline = minecraft.player.tickCount + TIMEOUT_TICKS;
					return RegressionActionProgress.WAITING;
				}
				return RegressionActionProgress.PASSED;
			}
			return minecraft.player.tickCount >= deadline
					? fail("Client block-placement fixture did not synchronize at the supported test cell")
					: RegressionActionProgress.WAITING;
		}

		private RegressionActionProgress awaitPlacement(int clientTick, Block expected) {
			if (serverCheck != null && serverCheck.isDone()) {
				RegressionActionProgress status = await(serverCheck);
				if (status != RegressionActionProgress.PASSED) {
					return status;
				}
				serverCheck = null;
				BlockState observed = observedState;
				if (observed != null && observed.is(expected)) {
					observe(Map.of("position", placement.toString(), "block", expected.toString()), observed.toString());
					return RegressionActionProgress.PASSED;
				}
			}
			if (clientTick >= deadline) {
				BlockState observed = observedState;
				observe(Map.of("position", placement.toString(), "block", expected.toString()), observed == null ? "no server sample" : observed.toString());
				return failAssertion("Server did not confirm placement at " + placement.toShortString());
			}
			if (serverCheck == null) {
				serverCheck = context.onServer(player -> observedState = player.serverLevel().getBlockState(placement));
			}
			return RegressionActionProgress.WAITING;
		}
	}
}
