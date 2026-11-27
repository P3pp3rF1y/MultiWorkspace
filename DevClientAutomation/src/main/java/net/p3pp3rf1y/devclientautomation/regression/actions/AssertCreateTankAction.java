package net.p3pp3rf1y.devclientautomation.regression.actions;

import com.google.gson.JsonObject;
import com.simibubi.create.content.contraptions.AbstractContraptionEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.neoforged.neoforge.fluids.capability.IFluidHandler;
import net.p3pp3rf1y.sophisticatedcore.linkedstorage.LinkedStorageEndpointRole;
import net.p3pp3rf1y.sophisticatedstorage.block.StorageBlockEntity;
import net.p3pp3rf1y.sophisticatedstorage.block.TankBlockEntity;
import net.p3pp3rf1y.sophisticatedstorage.block.TankStorageWrapper;
import net.p3pp3rf1y.sophisticatedstorage.common.gui.MovingTankContainerMenu;
import net.p3pp3rf1y.sophisticatedstorage.init.ModDataComponents;
import net.p3pp3rf1y.sophisticatedstoragecreateintegration.client.MountedTankScreen;
import net.p3pp3rf1y.sophisticatedstoragecreateintegration.storage.MountedTankStorage;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;

public final class AssertCreateTankAction extends TypedRegressionAction<AssertCreateTankAction.Arguments> {
	public record Arguments(String ref, int segment, int height, int amount, int capacity, int upgrades, int owners, int totalCapacity, int menuAmount) {
	}
	public AssertCreateTankAction() {
		super("assert.createTank", "1", Set.of(CLIENT_CAPABILITY, "sophisticatedstoragecreateintegration"));
	}
	@Override
	protected Arguments parseArguments(JsonObject args, String description) {
		requireOnly(args, Set.of("ref", "segment", "height", "amount", "capacity", "upgrades", "owners", "totalCapacity", "menuAmount"), description);
		return new Arguments(RegressionValueStore.requireName(requireString(args, "ref", description)), requireNonNegativeInt(args, "segment", description),
				requirePositiveInt(args, "height", description), requireNonNegativeInt(args, "amount", description),
				requirePositiveInt(args, "capacity", description), optionalNonNegativeInt(args, "upgrades", 0, description),
				requirePositiveInt(args, "owners", description), requirePositiveInt(args, "totalCapacity", description),
				args.has("menuAmount") ? requireNonNegativeInt(args, "menuAmount", description) : -1);
	}
	@Override
	protected RegressionValueContract values(Arguments args) {
		return RegressionValueContract.consuming(args.ref(), RegressionValueTypes.MOUNTED_TANK);
	}
	@Override
	protected RegressionActionExecution start(RegressionExecutionContext context, Arguments args) {
		return new TickRegressionActionExecution(context) {
			private CompletableFuture<Boolean> future;
			private Optional<LinkedStorageEndpointRole> expectedRole = Optional.empty();
			private int deadline = -1;
			@Override
			public RegressionActionProgress tick() {
				if (deadline < 0)
					deadline = context.coordinatorTicks() + 100;
				if (future == null)
					future = context.onServerResult(player -> {
						MountedTankHandle handle = context.values().require(args.ref(), MountedTankHandle.class);
						if (player.serverLevel().getEntity(handle.id()) == null)
							return false;
						AbstractContraptionEntity entity = handle.requireServer(player);
						BlockPos local = handle.rig().source().above(args.segment()).subtract(entity.getContraption().anchor);
						if (!(entity.getContraption().getStorage().getAllItemStorages().get(local) instanceof MountedTankStorage mounted))
							throw RegressionActionFailure.assertion("Selected segment missing from mounted storage: " + args.segment());
						MountedTankStorage owner = mounted.owner();
						expectedRole = StorageBlockEntity.getLinkedStorageEndpointRole(owner.getStorageStack());
						if (!(mounted.getStorageWrapper() instanceof TankStorageWrapper tank))
							throw RegressionActionFailure.assertion("Mounted segment has no native tank wrapper");
						long owners = entity.getContraption().getStorage().getAllItemStorages().entrySet().stream()
								.filter(e -> e.getValue() instanceof MountedTankStorage t && t.getOwnerPos().equals(e.getKey())).count();
						IFluidHandler fluids = entity.getContraption().getStorage().getFluids();
						int capacity = 0;
						for (int i = 0; i < fluids.getTanks(); i++)
							capacity += fluids.getTankCapacity(i);
						Map<String, Object> expected = Map.of("height", args.height(), "amount", args.amount(), "capacity", args.capacity(), "upgrades",
								args.upgrades(), "owners", args.owners(), "totalCapacity", args.totalCapacity());
						Map<String, Object> actual = new LinkedHashMap<>();
						actual.put("height", owner.getStorageStack().getOrDefault(ModDataComponents.TANK_HEIGHT, 1));
						actual.put("amount", tank.getTankFluidHandler().getFluidInTank(0).getAmount());
						actual.put("capacity", tank.getCapacity());
						actual.put("upgrades", tank.getUpgradeHandler().getSlotWrappers().size());
						actual.put("owners", (int) owners);
						actual.put("totalCapacity", capacity);
						observe(expected, actual);
						if (!expected.equals(actual))
							throw RegressionActionFailure.assertion("Mounted tank: " + expectedActual());
						return true;
					});
				RegressionActionProgress progress = await(future.thenAccept(loaded -> {
				}));
				if (progress == RegressionActionProgress.PASSED && !future.join()) {
					future = null;
					return context.coordinatorTicks() >= deadline ? failAssertion("Mounted tank entity did not reload") : RegressionActionProgress.WAITING;
				}
				if (progress != RegressionActionProgress.PASSED)
					return progress;
				MountedTankHandle handle = context.values().require(args.ref(), MountedTankHandle.class);
				boolean renderMatches = false;
				for (Entity candidate : context.minecraft().level.entitiesForRendering()) {
					if (!candidate.getUUID().equals(handle.id()) || !(candidate instanceof AbstractContraptionEntity entity))
						continue;
					BlockPos local = handle.rig().source().above(args.segment()).subtract(entity.getContraption().anchor);
					if (entity.getContraption().getStorage().getAllItemStorages().get(local) instanceof MountedTankStorage mounted
							&& entity.getContraption().getBlockEntityClientSide(mounted.getOwnerPos()) instanceof TankBlockEntity tank) {
						Map<String, Object> expected = Map.of("renderAmount", args.amount(), "renderCapacity", args.capacity(), "renderHeight", args.height());
						Map<String, Object> actual = Map.of("renderAmount", tank.getStorageWrapper().getTankFluidHandler().getFluidInTank(0).getAmount(),
								"renderCapacity", tank.getRenderCapacity(), "renderHeight", tank.getHeight());
						observe(expected, actual);
						renderMatches = expected.equals(actual);
					}
					break;
				}
				if (!renderMatches)
					return context.coordinatorTicks() >= deadline
							? failAssertion("Mounted tank render did not synchronize: " + expectedActual())
							: RegressionActionProgress.WAITING;
				if (args.menuAmount() < 0)
					return RegressionActionProgress.PASSED;
				if (context.minecraft().screen instanceof MountedTankScreen screen
						&& context.minecraft().player.containerMenu instanceof MovingTankContainerMenu menu
						&& menu.getEntity().filter(entity -> entity.getUUID().equals(handle.id())).isPresent()
						&& screen.getLinkedStorageEndpointRole().equals(expectedRole) && menu.getFluid().getAmount() == args.menuAmount()
						&& menu.getCapacity() == args.capacity() && menu.getExtraSlots().size() == 4)
					return RegressionActionProgress.PASSED;
				return context.coordinatorTicks() >= deadline
						? failAssertion("Mounted tank screen/link indicator/gauge/four slots did not synchronize")
						: RegressionActionProgress.WAITING;
			}
		};
	}
}
