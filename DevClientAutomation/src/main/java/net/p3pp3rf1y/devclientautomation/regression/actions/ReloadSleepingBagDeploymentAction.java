package net.p3pp3rf1y.devclientautomation.regression.actions;

import com.google.gson.JsonObject;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.p3pp3rf1y.sophisticatedbackpacks.SophisticatedBackpacks;
import net.p3pp3rf1y.sophisticatedbackpacks.backpack.BackpackBlockEntity;
import net.p3pp3rf1y.sophisticatedbackpacks.upgrades.sleeping.SleepingBagDeployment;
import net.p3pp3rf1y.sophisticatedbackpacks.upgrades.sleeping.SleepingBagService;
import net.p3pp3rf1y.sophisticatedcore.util.WorldHelper;

import javax.annotation.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CompletableFuture;

public final class ReloadSleepingBagDeploymentAction extends TypedRegressionAction<ReloadSleepingBagDeploymentAction.Arguments> {
	public record Arguments() {
	}

	public ReloadSleepingBagDeploymentAction() {
		super("fixture.sleepingBag.reloadBlockEntities", "1", Set.of(CLIENT_CAPABILITY, SophisticatedBackpacks.MOD_ID));
	}

	@Override
	protected Arguments parseArguments(JsonObject args, String description) {
		requireNoArguments(args, description);
		return new Arguments();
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
						ServerLevel level = player.serverLevel();
						if (!(level.getBlockEntity(context.target()) instanceof BackpackBlockEntity backpack)) {
							throw RegressionActionFailure.infrastructure("Reload requires a placed sleeping bag");
						}
						SleepingBagDeployment deployment = SleepingBagService.getUpgrade(backpack.getStorageWrapper()).orElseThrow().getDeployment()
								.orElseThrow();
						List<BlockPos> positions = List.of(context.target(), deployment.head(), deployment.foot());
						List<CompoundTag> tags = new ArrayList<>();
						for (BlockPos pos : positions) {
							context.journal().recordBlock(level, pos);
							tags.add(level.getBlockEntity(pos).saveWithFullMetadata(level.registryAccess()));
						}
						for (BlockPos pos : positions) {
							level.getBlockEntity(pos).onChunkUnloaded();
							level.getChunkAt(pos).removeBlockEntity(pos);
						}
						for (int index = 0; index < positions.size(); index++) {
							BlockPos pos = positions.get(index);
							BlockEntity replacement = BlockEntity.loadStatic(pos, level.getBlockState(pos), tags.get(index), level.registryAccess());
							if (replacement == null) {
								throw RegressionActionFailure.infrastructure("Sleeping bag deployment block entity failed to load at " + pos);
							}
							level.getChunkAt(pos).addAndRegisterBlockEntity(replacement);
							WorldHelper.notifyBlockUpdate(replacement);
						}
					});
				}
				return await(future);
			}
		};
	}
}
