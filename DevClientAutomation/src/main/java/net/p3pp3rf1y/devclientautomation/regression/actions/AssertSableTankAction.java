package net.p3pp3rf1y.devclientautomation.regression.actions;

import com.google.gson.JsonObject;
import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.api.SubLevelAssemblyHelper.AssemblyTransform;
import dev.ryanhcode.sable.api.sublevel.ServerSubLevelContainer;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.fluids.FluidStack;
import net.p3pp3rf1y.devclientautomation.regression.DisposableRuntime;
import net.p3pp3rf1y.sophisticatedstorage.block.TankBlockEntity;
import net.p3pp3rf1y.sophisticatedstorage.item.TankBlockItem;

import javax.annotation.Nullable;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

public final class AssertSableTankAction extends TypedRegressionAction<AssertSableTankAction.Arguments> {
	public record Arguments(String ref, int tankCount, int height, String fluidType, int fluid, int capacity, int extraTankItems, int observationTicks) {
	}

	public AssertSableTankAction() {
		super("assert.sableTank", "1", Set.of(CLIENT_CAPABILITY, Sable.MOD_ID, DisposableRuntime.CAPABILITY));
	}

	@Override
	protected Arguments parseArguments(JsonObject args, String description) {
		requireOnly(args, Set.of("ref", "tankCount", "height", "fluidType", "fluid", "capacity", "extraTankItems", "observationTicks"), description);
		return new Arguments(RegressionValueStore.requireName(requireString(args, "ref", description)), requirePositiveInt(args, "tankCount", description),
				requirePositiveInt(args, "height", description), requireString(args, "fluidType", description),
				requireNonNegativeInt(args, "fluid", description), requirePositiveInt(args, "capacity", description),
				requireNonNegativeInt(args, "extraTankItems", description), optionalNonNegativeInt(args, "observationTicks", 0, description));
	}

	@Override
	protected RegressionValueContract values(Arguments arguments) {
		return RegressionValueContract.consuming(arguments.ref(), RegressionValueTypes.SABLE_SUB_LEVEL);
	}

	@Override
	protected RegressionActionExecution start(RegressionExecutionContext context, Arguments arguments) {
		return new TickRegressionActionExecution(context) {
			@Nullable
			private CompletableFuture<Void> future;
			private final Set<UUID> observedTankItems = new LinkedHashSet<>();
			private int observationStarted = -1;

			@Override
			public RegressionActionProgress tick() {
				if (future == null) {
					future = context.onServer(player -> verify(context, arguments, player.serverLevel(), observedTankItems));
				}
				RegressionActionProgress progress = await(future);
				if (progress != RegressionActionProgress.PASSED) {
					return progress;
				}
				if (observationStarted < 0) {
					observationStarted = context.coordinatorTicks();
				}
				if (context.coordinatorTicks() - observationStarted >= arguments.observationTicks()) {
					return RegressionActionProgress.PASSED;
				}
				future = null;
				return RegressionActionProgress.WAITING;
			}
		};
	}

	private static void verify(RegressionExecutionContext context, Arguments arguments, ServerLevel playerLevel, Set<UUID> observedTankItems) {
		SableSubLevelHandle handle = context.values().require(arguments.ref(), SableSubLevelHandle.class);
		if (!playerLevel.dimension().equals(handle.parentDimension())) {
			throw RegressionActionFailure.assertion("Sable handle belongs to a different parent dimension");
		}
		ServerSubLevelContainer container = ServerSubLevelContainer.getContainer(playerLevel);
		if (container == null) {
			throw RegressionActionFailure.infrastructure("Sable sub-level container is unavailable");
		}
		if (!(container.getSubLevel(handle.subLevelId()) instanceof ServerSubLevel subLevel)) {
			throw RegressionActionFailure.assertion("Exact Sable sub-level is unavailable");
		}
		AssemblyTransform transform = new AssemblyTransform(handle.anchor(), subLevel.getPlot().getCenterBlock(), 0, Rotation.NONE, playerLevel);
		List<SegmentSnapshot> segments = new ArrayList<>();
		for (int offset = 0; offset < arguments.height(); offset++) {
			BlockPos position = transform.apply(handle.source().above(offset));
			segments.add(snapshot(offset, position, playerLevel));
		}
		observedTankItems.addAll(handle.ownedTankItemIds());
		AABB sourceBounds = new AABB(handle.source()).minmax(new AABB(handle.source().above(arguments.height() - 1))).inflate(1.0);
		BlockPos destinationLower = transform.apply(handle.source());
		AABB destinationBounds = new AABB(destinationLower).minmax(new AABB(transform.apply(handle.source().above(arguments.height() - 1)))).inflate(1.0);
		recordNewTankDrops(context, playerLevel, sourceBounds, handle.preCommandItemIds(), observedTankItems);
		recordNewTankDrops(context, playerLevel, destinationBounds, handle.preCommandItemIds(), observedTankItems);
		List<String> extraTankDiagnostics = ownedTankDiagnostics(playerLevel, observedTankItems);
		List<String> mismatches = new ArrayList<>();
		BlockPos mappedLower = transform.apply(handle.source());
		if (arguments.tankCount() != arguments.height()) {
			mismatches.add("tankCount expected " + arguments.height() + " but requested " + arguments.tankCount());
		}
		for (SegmentSnapshot segment : segments) {
			if (!segment.present()) {
				mismatches.add("segment " + segment.offset() + " missing at " + segment.position());
				continue;
			}
			if (segment.ownerPosition() == null) {
				mismatches.add("segment " + segment.offset() + " has no canonical owner");
			} else if (!segment.ownerPosition().equals(mappedLower)) {
				mismatches.add("segment " + segment.offset() + " owner expected " + mappedLower + " but was " + segment.ownerPosition());
			}
			if (segment.reportedHeight() != arguments.height()) {
				mismatches.add("segment " + segment.offset() + " height expected " + arguments.height() + " but was " + segment.reportedHeight());
			}
			if (!arguments.fluidType().equals(segment.fluidType())) {
				mismatches.add("segment " + segment.offset() + " fluid type expected " + arguments.fluidType() + " but was " + segment.fluidType());
			}
			if (segment.fluidAmount() != arguments.fluid()) {
				mismatches.add("segment " + segment.offset() + " fluid amount expected " + arguments.fluid() + " but was " + segment.fluidAmount());
			}
			if (segment.capacity() != arguments.capacity()) {
				mismatches.add("segment " + segment.offset() + " capacity expected " + arguments.capacity() + " but was " + segment.capacity());
			}
		}
		if (extraTankDiagnostics.size() != arguments.extraTankItems()) {
			mismatches.add("owned extra tank items expected " + arguments.extraTankItems() + " but found " + extraTankDiagnostics.size());
		}
		if (!mismatches.isEmpty()) {
			throw RegressionActionFailure
					.assertion("Sable tank snapshot=" + segments + "; ownedTankItems=" + extraTankDiagnostics + "; mismatches=" + mismatches);
		}
	}

	private static SegmentSnapshot snapshot(int offset, BlockPos position, ServerLevel level) {
		if (!(level.getBlockEntity(position) instanceof TankBlockEntity tank)) {
			return new SegmentSnapshot(offset, position, false, null, -1, "absent", -1, -1);
		}
		BlockPos ownerPosition = tank.getPrimary().map(TankBlockEntity::getBlockPos).orElse(null);
		FluidStack fluid = tank.getStorageWrapper().getTankFluidHandler().getFluidInTank(0);
		String fluidType = BuiltInRegistries.FLUID.getKey(fluid.getFluid()).toString();
		int capacity = tank.getStorageWrapper().getTankFluidHandler().getTankCapacity(0);
		return new SegmentSnapshot(offset, position, true, ownerPosition, tank.getHeight(), fluidType, fluid.getAmount(), capacity);
	}

	private static void recordNewTankDrops(RegressionExecutionContext context, ServerLevel level, AABB bounds, Set<UUID> existing, Set<UUID> observed) {
		for (ItemEntity item : level.getEntitiesOfClass(ItemEntity.class, bounds)) {
			if (!existing.contains(item.getUUID()) && item.getItem().getItem() instanceof TankBlockItem) {
				context.journal().recordCreatedEntity(item);
				observed.add(item.getUUID());
			}
		}
	}

	private static List<String> ownedTankDiagnostics(ServerLevel level, Set<UUID> ownedItemIds) {
		List<String> diagnostics = new ArrayList<>();
		for (UUID ownedItemId : ownedItemIds) {
			if (level.getEntity(ownedItemId) instanceof ItemEntity item && item.getItem().getItem() instanceof TankBlockItem) {
				diagnostics.add("item=" + BuiltInRegistries.ITEM.getKey(item.getItem().getItem()) + ",entityUUID=" + item.getUUID() + ",position="
						+ item.blockPosition() + ",count=" + item.getItem().getCount());
			} else {
				diagnostics.add("entityUUID=" + ownedItemId + ",observedTankDropNoLongerLoaded=true");
			}
		}
		return diagnostics;
	}

	private record SegmentSnapshot(int offset, BlockPos position, boolean present, @Nullable BlockPos ownerPosition, int reportedHeight, String fluidType,
			int fluidAmount, int capacity) {
	}
}
