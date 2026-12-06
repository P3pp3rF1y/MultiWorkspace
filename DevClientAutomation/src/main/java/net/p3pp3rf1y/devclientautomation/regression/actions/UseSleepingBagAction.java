package net.p3pp3rf1y.devclientautomation.regression.actions;

import com.google.gson.JsonObject;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.p3pp3rf1y.sophisticatedbackpacks.SophisticatedBackpacks;
import net.p3pp3rf1y.sophisticatedbackpacks.backpack.BackpackBlockEntity;
import net.p3pp3rf1y.sophisticatedbackpacks.upgrades.sleeping.SleepingBagDeployment;
import net.p3pp3rf1y.sophisticatedbackpacks.upgrades.sleeping.SleepingBagService;

import javax.annotation.Nullable;

import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;

public final class UseSleepingBagAction extends TypedRegressionAction<UseSleepingBagAction.Arguments> {
	private static final int TIMEOUT_TICKS = 80;
	private static final int AWAKE_OBSERVATION_TICKS = 10;

	public record Arguments(boolean sleeping) {
	}

	public UseSleepingBagAction() {
		super("player.useSleepingBag", "1", Set.of(CLIENT_CAPABILITY, SophisticatedBackpacks.MOD_ID));
	}

	@Override
	protected Arguments parseArguments(JsonObject args, String description) {
		requireOnly(args, Set.of("sleeping"), description);
		return new Arguments(optionalBoolean(args, "sleeping", true, description));
	}

	@Override
	protected RegressionActionExecution start(RegressionExecutionContext context, Arguments args) {
		return new TickRegressionActionExecution(context) {
			@Nullable
			private CompletableFuture<Void> future;
			@Nullable
			private CompoundTag originalSpawn;
			@Nullable
			private BlockPos head;
			private boolean clicked;
			private boolean serverMatches;
			private int clickTick;

			@Override
			public RegressionActionProgress tick() {
				if (future == null) {
					future = context.onServer(clicked ? this::checkServerState : this::prepareSleepingBag);
				}
				RegressionActionProgress progress = await(future);
				if (progress != RegressionActionProgress.PASSED) {
					return progress;
				}
				future = null;
				Minecraft minecraft = context.minecraft();
				if (!clicked) {
					clickSleepingBag(minecraft);
					return RegressionActionProgress.WAITING;
				}
				return checkClientState(minecraft);
			}

			private void prepareSleepingBag(ServerPlayer player) {
				originalSpawn = captureSpawn(player);
				if (!(player.level().getBlockEntity(context.target()) instanceof BackpackBlockEntity backpack)) {
					throw RegressionActionFailure.infrastructure("Sleeping requires the placed backpack");
				}
				SleepingBagDeployment deployment = SleepingBagService.getUpgrade(backpack.getBackpackWrapper()).orElseThrow().getDeployment().orElseThrow();
				head = deployment.head();
			}

			private void clickSleepingBag(Minecraft minecraft) {
				minecraft.gameMode.useItemOn(minecraft.player, InteractionHand.MAIN_HAND, new BlockHitResult(Vec3.atCenterOf(head), Direction.UP, head, false));
				clicked = true;
				clickTick = minecraft.player.tickCount;
			}

			private void checkServerState(ServerPlayer player) {
				if (!originalSpawn.equals(captureSpawn(player))) {
					throw RegressionActionFailure.assertion("Sleeping bag changed the player's spawn data");
				}
				serverMatches = player.isSleeping() == args.sleeping();
			}

			private RegressionActionProgress checkClientState(Minecraft minecraft) {
				boolean clientMatches = minecraft.player.isSleeping() == args.sleeping();
				observe(args, Map.of("serverMatches", serverMatches, "clientMatches", clientMatches, "spawnUnchanged", true));
				int elapsedTicks = minecraft.player.tickCount - clickTick;
				if (serverMatches && clientMatches && (args.sleeping() || elapsedTicks > AWAKE_OBSERVATION_TICKS)) {
					return RegressionActionProgress.PASSED;
				}
				return elapsedTicks >= TIMEOUT_TICKS
						? failAssertion("Sleep/spawn state did not converge: " + expectedActual())
						: RegressionActionProgress.WAITING;
			}
		};
	}

	private static CompoundTag captureSpawn(ServerPlayer player) {
		CompoundTag data = new CompoundTag();
		data.putString("dimension", player.getRespawnDimension().location().toString());
		data.putFloat("angle", player.getRespawnAngle());
		data.putBoolean("forced", player.isRespawnForced());
		if (player.getRespawnPosition() != null) {
			data.putLong("position", player.getRespawnPosition().asLong());
		}
		return data;
	}
}
