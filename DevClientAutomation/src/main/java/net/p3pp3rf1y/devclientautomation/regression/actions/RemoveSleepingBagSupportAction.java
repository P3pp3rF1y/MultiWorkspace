package net.p3pp3rf1y.devclientautomation.regression.actions;

import com.google.gson.JsonObject;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.phys.AABB;
import net.p3pp3rf1y.sophisticatedbackpacks.SophisticatedBackpacks;
import net.p3pp3rf1y.sophisticatedbackpacks.backpack.BackpackBlockEntity;
import net.p3pp3rf1y.sophisticatedbackpacks.upgrades.sleeping.SleepingBagDeployment;
import net.p3pp3rf1y.sophisticatedbackpacks.upgrades.sleeping.SleepingBagService;

import javax.annotation.Nullable;

import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.stream.Collectors;

public final class RemoveSleepingBagSupportAction extends TypedRegressionAction<RemoveSleepingBagSupportAction.Arguments> {
	public record Arguments(String part) {
	}

	public RemoveSleepingBagSupportAction() {
		super("world.removeSleepingBagSupport", "1", Set.of(CLIENT_CAPABILITY, SophisticatedBackpacks.MOD_ID));
	}

	@Override
	protected Arguments parseArguments(JsonObject args, String description) {
		requireOnly(args, Set.of("part"), description);
		String part = optionalString(args, "part", "head", description);
		if (!Set.of("head", "foot").contains(part)) {
			throw new IllegalArgumentException("Invalid sleeping bag support part on " + description);
		}
		return new Arguments(part);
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
							throw RegressionActionFailure.infrastructure("Support removal requires a placed sleeping bag");
						}
						SleepingBagDeployment deployment = SleepingBagService.getUpgrade(backpack.getBackpackWrapper()).orElseThrow().getDeployment()
								.orElseThrow();
						BlockPos support = (args.part().equals("head") ? deployment.head() : deployment.foot()).below();
						BlockPos otherSupport = (args.part().equals("head") ? deployment.foot() : deployment.head()).below();
						context.journal().recordBlock(level, support);
						AABB bounds = new AABB(support).inflate(6);
						Set<UUID> previousDrops = level.getEntitiesOfClass(ItemEntity.class, bounds).stream().map(ItemEntity::getUUID)
								.collect(Collectors.toSet());

						boolean removed = level.destroyBlock(support, true, player) && level.getBlockState(support).isAir();

						context.journal().recordNewItemDrops(level, bounds, previousDrops);
						boolean otherSupported = level.getBlockState(otherSupport).isFaceSturdy(level, otherSupport, Direction.UP);
						observe(Map.of("removed", true, "otherSupported", true), Map.of("removed", removed, "otherSupported", otherSupported));
						if (!removed || !otherSupported) {
							throw RegressionActionFailure.assertion("Support removal did not leave exactly one supported half");
						}
					});
				}
				return await(future);
			}
		};
	}
}
