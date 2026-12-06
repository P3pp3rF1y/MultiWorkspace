package net.p3pp3rf1y.devclientautomation.regression.actions;

import com.google.gson.JsonObject;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BedPart;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.p3pp3rf1y.sophisticatedbackpacks.SophisticatedBackpacks;
import net.p3pp3rf1y.sophisticatedbackpacks.backpack.BackpackBlock;
import net.p3pp3rf1y.sophisticatedbackpacks.backpack.BackpackBlockEntity;
import net.p3pp3rf1y.sophisticatedbackpacks.backpack.BackpackItem;
import net.p3pp3rf1y.sophisticatedbackpacks.init.ModBlocks;
import net.p3pp3rf1y.sophisticatedbackpacks.init.ModDataComponents;
import net.p3pp3rf1y.sophisticatedbackpacks.upgrades.sleeping.SleepingBagBlockEntity;
import net.p3pp3rf1y.sophisticatedbackpacks.upgrades.sleeping.SleepingBagDeployment;
import net.p3pp3rf1y.sophisticatedbackpacks.upgrades.sleeping.SleepingBagService;
import net.p3pp3rf1y.sophisticatedbackpacks.upgrades.sleeping.SleepingUpgradeItem;
import net.p3pp3rf1y.sophisticatedcore.init.ModCoreDataComponents;
import net.p3pp3rf1y.sophisticatedcore.renderdata.RenderData;

import javax.annotation.Nullable;

import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;

public final class AssertSleepingBagDeploymentAction extends TypedRegressionAction<AssertSleepingBagDeploymentAction.Arguments> {
	public record Arguments(boolean deployed, boolean keyEnabled, boolean backpackPresent, boolean awake, int returnedSlot) {
	}

	public AssertSleepingBagDeploymentAction() {
		super("assert.sleepingBagDeployment", "6", Set.of(CLIENT_CAPABILITY, SophisticatedBackpacks.MOD_ID));
	}

	@Override
	protected Arguments parseArguments(JsonObject args, String description) {
		requireOnly(args, Set.of("deployed", "keyEnabled", "backpackPresent", "awake", "returnedSlot"), description);
		boolean present = optionalBoolean(args, "backpackPresent", true, description);
		boolean deployed = optionalBoolean(args, "deployed", true, description);
		if (!present && deployed) {
			throw new IllegalArgumentException("Absent backpack cannot have a placed sleeping bag on " + description);
		}
		boolean awake = optionalBoolean(args, "awake", false, description);
		int returnedSlot = args.has("returnedSlot") ? requireNonNegativeInt(args, "returnedSlot", description) : -1;
		if (returnedSlot > 40 || (returnedSlot >= 0 && present)) {
			throw new IllegalArgumentException("returnedSlot requires an absent placed backpack and a valid inventory slot on " + description);
		}
		return new Arguments(deployed, optionalBoolean(args, "keyEnabled", false, description), present, !deployed || awake, returnedSlot);
	}

	@Override
	protected RegressionActionExecution start(RegressionExecutionContext context, Arguments args) {
		return new TickRegressionActionExecution(context) {
			@Nullable
			private CompletableFuture<Void> future;
			private boolean serverMatches;
			private int deadline = -1;

			@Override
			public RegressionActionProgress tick() {
				if (deadline < 0) {
					deadline = context.minecraft().player.tickCount + 100;
				}
				if (future == null) {
					future = context.onServer(player -> serverMatches = matchesPlayer(player, args) && matches(player.level(), context.target(), args));
				}
				RegressionActionProgress progress = await(future);
				if (progress != RegressionActionProgress.PASSED) {
					return progress;
				}
				future = null;
				boolean clientMatches = context.minecraft().level != null && matchesPlayer(context.minecraft().player, args)
						&& matches(context.minecraft().level, context.target(), args);
				observe(args, Map.of("serverMatches", serverMatches, "clientMatches", clientMatches));
				if (serverMatches && clientMatches) {
					return RegressionActionProgress.PASSED;
				}
				return context.minecraft().player.tickCount >= deadline
						? failAssertion("Sleeping bag deployment did not reach the expected state: " + expectedActual())
						: RegressionActionProgress.WAITING;
			}
		};
	}

	private static boolean matchesPlayer(Player player, Arguments args) {
		if (args.awake() && player.isSleeping()) {
			return false;
		}
		if (args.returnedSlot() < 0) {
			return true;
		}
		ItemStack returned = player.getInventory().getItem(args.returnedSlot());
		return returned.getItem() instanceof BackpackItem && returned.getCount() == 1
				&& SleepingBagService.hasRolledBag(returned.getOrDefault(ModCoreDataComponents.RENDER_DATA, RenderData.EMPTY))
				&& player.getMainHandItem().isEmpty();
	}

	private static boolean matches(Level level, BlockPos owner, Arguments args) {
		if (!args.backpackPresent()) {
			return !(level.getBlockEntity(owner) instanceof BackpackBlockEntity) && BlockPos.betweenClosedStream(owner.offset(-3, 0, -3), owner.offset(3, 0, 3))
					.noneMatch(pos -> level.getBlockState(pos).is(ModBlocks.SLEEPING_BAG.get()));
		}
		if (!(level.getBlockEntity(owner) instanceof BackpackBlockEntity backpack)) {
			return false;
		}
		if (!matchesRolledBagShape(level, owner, !args.deployed())) {
			return false;
		}
		RenderData renderData = backpack.getBackpackWrapper().getRenderDataHandler().getData();
		Optional<ItemStack> optional = level.isClientSide()
				? SleepingBagService.getRenderUpgrade(renderData).map(template -> template.create())
				: SleepingBagService.getUpgrade(backpack.getStorageWrapper()).map(upgrade -> upgrade.getUpgradeStack());
		if (optional.isEmpty()) {
			return false;
		}
		ItemStack upgrade = optional.get();
		long halves = BlockPos.betweenClosedStream(owner.offset(-3, 0, -3), owner.offset(3, 0, 3))
				.filter(pos -> level.getBlockState(pos).is(ModBlocks.SLEEPING_BAG.get())).count();
		if (upgrade.has(ModDataComponents.SLEEPING_BAG_DEPLOYMENT) != args.deployed()
				|| upgrade.getOrDefault(ModDataComponents.SLEEPING_KEY_INTERACTION, false) != args.keyEnabled() || halves != (args.deployed() ? 2 : 0)
				|| SleepingBagService.hasRolledBag(renderData) == args.deployed()) {
			return false;
		}
		return !args.deployed() || matchesDeployedBag(level, owner, upgrade);
	}

	private static boolean matchesRolledBagShape(Level level, BlockPos owner, boolean rolled) {
		BlockState state = level.getBlockState(owner);
		return state.getValue(BackpackBlock.SLEEPING_BAG) == rolled && (state.getCollisionShape(level, owner).bounds().maxY > 1) == rolled
				&& (state.getShape(level, owner).bounds().maxY > 1) == rolled
				&& (state.getVisualShape(level, owner, CollisionContext.empty()).bounds().maxY > 1) == rolled
				&& (state.getBlockSupportShape(level, owner).bounds().maxY > 1) == rolled;
	}

	private static boolean matchesDeployedBag(Level level, BlockPos owner, ItemStack upgrade) {
		SleepingBagDeployment deployment = upgrade.get(ModDataComponents.SLEEPING_BAG_DEPLOYMENT);
		return deployment.backpack().equals(GlobalPos.of(level.dimension(), owner))
				&& matchesBagHalf(level, deployment.head(), deployment, BedPart.HEAD, upgrade)
				&& matchesBagHalf(level, deployment.foot(), deployment, BedPart.FOOT, upgrade);
	}

	private static boolean matchesBagHalf(Level level, BlockPos pos, SleepingBagDeployment deployment, BedPart part, ItemStack upgrade) {
		return level.getBlockEntity(pos) instanceof SleepingBagBlockEntity bag && bag.getDeployment().filter(deployment::equals).isPresent()
				&& bag.getColor() == SleepingUpgradeItem.getColor(upgrade) && bag.getBlockState().getValue(BedBlock.FACING) == deployment.facing()
				&& bag.getBlockState().getValue(BedBlock.PART) == part;
	}
}
