package net.p3pp3rf1y.devclientautomation.regression.actions;

import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.api.SubLevelAssemblyHelper.AssemblyTransform;
import dev.ryanhcode.sable.api.sublevel.ServerSubLevelContainer;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.p3pp3rf1y.devclientautomation.DevClientAutomation;
import net.p3pp3rf1y.devclientautomation.compat.sable.SablePlotOccupancy;
import net.p3pp3rf1y.devclientautomation.regression.DisposableRuntime;
import net.p3pp3rf1y.sophisticatedstorage.block.TankBlockEntity;
import net.p3pp3rf1y.sophisticatedstorage.item.TankBlockItem;

import javax.annotation.Nullable;

import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.stream.Collectors;

abstract class SableAssembleAction<A> extends TypedRegressionAction<A> {
	private static final ResourceLocation EXTERNAL_RESOURCE = ResourceLocation.fromNamespaceAndPath(DevClientAutomation.MOD_ID, "sable_sub_level");
	private static final int OBSERVATION_TIMEOUT_TICKS = 100;
	private static final int MAX_TANK_HEIGHT = 3;
	private static final String SELECTION = "selection";
	private static final String POSITION = "position";
	private static final String STATE = "state";

	protected SableAssembleAction(String id) {
		super(id, "1", Set.of(CLIENT_CAPABILITY, Sable.MOD_ID, DisposableRuntime.CAPABILITY));
	}

	protected abstract String saveAs(A arguments);

	protected abstract int height(A arguments, ServerLevel level, BlockPos target);

	protected abstract BlockPos commandAnchor(A arguments, BlockPos target, int height);

	protected abstract String command(A arguments, BlockPos anchor);

	protected boolean includesSupportingBlock(A arguments) {
		return false;
	}

	@Override
	protected final RegressionActionExecution start(RegressionExecutionContext context, A arguments) {
		return new TickRegressionActionExecution(context) {
			@Nullable
			private CompletableFuture<Prepared> preparation;
			@Nullable
			private CompletableFuture<SableSubLevelHandle> observation;
			@Nullable
			private Prepared prepared;
			private int deadline = -1;
			private boolean commandSent;

			@Override
			public RegressionActionProgress tick() {
				if (preparation == null) {
					preparation = context.onServerResult(player -> prepare(context, arguments, player.serverLevel()));
				}
				if (!preparation.isDone()) {
					return RegressionActionProgress.WAITING;
				}
				if (prepared == null) {
					prepared = preparation.join();
					deadline = context.coordinatorTicks() + OBSERVATION_TIMEOUT_TICKS;
				}
				if (!commandSent) {
					context.minecraft().player.connection.sendCommand(command(arguments, prepared.anchor()));
					commandSent = true;
					return RegressionActionProgress.WAITING;
				}
				if (observation == null) {
					observation = context
							.onServerResult(player -> SableAssembleAction.this.observe(context, prepared, saveAs(arguments), player.serverLevel()));
				}
				if (!observation.isDone()) {
					return RegressionActionProgress.WAITING;
				}
				SableSubLevelHandle handle = observation.join();
				if (handle == null) {
					observation = null;
					return context.coordinatorTicks() >= deadline
							? failAssertion("Sable command did not create one positively validated tank sub-level")
							: RegressionActionProgress.WAITING;
				}
				return RegressionActionProgress.PASSED;
			}
		};
	}

	private Prepared prepare(RegressionExecutionContext context, A arguments, ServerLevel level) {
		BlockPos target = context.target();
		int height = height(arguments, level, target);
		if (height < 1 || height > MAX_TANK_HEIGHT) {
			throw RegressionActionFailure.assertion("Sable assembly selection must contain one to three tank segments");
		}
		BlockPos anchor = commandAnchor(arguments, target, height);
		BlockPos lower = anchor.equals(target) ? target : anchor.below(height - 1);
		Map<BlockPos, BlockState> selection = new LinkedHashMap<>();
		for (int offset = 0; offset < height; offset++) {
			BlockPos position = lower.above(offset);
			BlockState state = level.getBlockState(position);
			if (state.isAir() || !(level.getBlockEntity(position) instanceof TankBlockEntity)) {
				throw RegressionActionFailure.assertion("Sable assembly selection must contain only occupied tank segments");
			}
			selection.put(position, state);
		}
		if (includesSupportingBlock(arguments)) {
			BlockPos support = lower.below();
			BlockState state = level.getBlockState(support);
			if (state.isAir()) {
				throw RegressionActionFailure.assertion("Connected Sable assembly requires an occupied direct support block");
			}
			selection.put(support, state);
			verifyConnectedSelection(level, selection);
		}
		if (selection.size() > SablePlotOccupancy.MAX_SELECTED_BLOCKS) {
			throw RegressionActionFailure.assertion("Sable assembly selection exceeds the supported fixture bound");
		}
		for (BlockPos position : selection.keySet()) {
			context.journal().recordBlock(level, position);
		}
		ServerSubLevelContainer container = ServerSubLevelContainer.getContainer(level);
		if (container == null) {
			throw RegressionActionFailure.infrastructure("Sable sub-level container is unavailable");
		}
		Set<UUID> existingSubLevels = container.getAllSubLevels().stream().map(ServerSubLevel::getUniqueId).collect(Collectors.toUnmodifiableSet());
		AABB sourceBounds = new AABB(lower).minmax(new AABB(lower.above(height - 1))).inflate(1.0);
		Set<UUID> existingItems = itemIds(level, sourceBounds);
		CompoundTag state = new CompoundTag();
		state.putString("dimension", level.dimension().location().toString());
		state.putLong("anchor", anchor.asLong());
		state.putLong("source", lower.asLong());
		state.putInt("height", selection.size());
		state.putUUID("subLevel", new UUID(0L, 0L));
		state.put(SELECTION, writeSelection(selection));
		UUID resourceId = context.journal().recordExternalResource(EXTERNAL_RESOURCE, state);
		return new Prepared(level.dimension(), anchor, lower, height, Map.copyOf(selection), existingSubLevels, existingItems, sourceBounds, resourceId);
	}

	@Nullable
	private SableSubLevelHandle observe(RegressionExecutionContext context, Prepared prepared, String saveAs, ServerLevel level) {
		if (!level.dimension().equals(prepared.dimension()) || !sourceRemoved(level, prepared.selection())) {
			return null;
		}
		ServerSubLevelContainer container = ServerSubLevelContainer.getContainer(level);
		if (container == null) {
			throw RegressionActionFailure.infrastructure("Sable sub-level container is unavailable");
		}
		List<ServerSubLevel> candidates = container.getAllSubLevels().stream()
				.filter(candidate -> !prepared.preCommandSubLevels().contains(candidate.getUniqueId()))
				.filter(candidate -> matchesCompleteSelection(level, candidate, prepared.anchor(), prepared.selection())).toList();
		if (candidates.size() != 1) {
			return null;
		}
		ServerSubLevel subLevel = candidates.getFirst();
		AssemblyTransform transform = new AssemblyTransform(prepared.anchor(), subLevel.getPlot().getCenterBlock(), 0, Rotation.NONE, level);
		AABB destinationBounds = new AABB(transform.apply(prepared.lower())).minmax(new AABB(transform.apply(prepared.lower().above(prepared.height() - 1))))
				.inflate(1.0);
		Set<UUID> ownedItems = new LinkedHashSet<>();
		ownedItems.addAll(newTankItemIds(level, prepared.sourceBounds(), prepared.preCommandItems()));
		ownedItems.addAll(newTankItemIds(level, destinationBounds, prepared.preCommandItems()));
		context.journal().recordNewItemDrops(level, prepared.sourceBounds(), prepared.preCommandItems());
		context.journal().recordNewItemDrops(level, destinationBounds, prepared.preCommandItems());
		CompoundTag state = new CompoundTag();
		state.putString("dimension", prepared.dimension().location().toString());
		state.putLong("anchor", prepared.anchor().asLong());
		state.putLong("source", prepared.lower().asLong());
		state.putInt("height", prepared.selection().size());
		state.putUUID("subLevel", subLevel.getUniqueId());
		state.put(SELECTION, writeSelection(prepared.selection()));
		context.journal().updateExternalResource(prepared.resourceId(), state);
		SableSubLevelHandle handle = new SableSubLevelHandle(prepared.dimension(), subLevel.getUniqueId(), prepared.anchor(), prepared.lower(),
				subLevel.getPlot().getCenterBlock(), prepared.preCommandItems(), prepared.preCommandSubLevels(), ownedItems);
		context.values().put(saveAs, SableSubLevelHandle.class, handle);
		return handle;
	}

	private static boolean sourceRemoved(ServerLevel level, Map<BlockPos, BlockState> selection) {
		for (BlockPos position : selection.keySet()) {
			if (!level.getBlockState(position).isAir()) {
				return false;
			}
		}
		return true;
	}

	private static void verifyConnectedSelection(ServerLevel level, Map<BlockPos, BlockState> selection) {
		for (BlockPos position : selection.keySet()) {
			for (int x = -1; x <= 1; x++) {
				for (int y = -1; y <= 1; y++) {
					for (int z = -1; z <= 1; z++) {
						if (x == 0 && y == 0 && z == 0 || Math.abs(x) + Math.abs(y) + Math.abs(z) == 3) {
							continue;
						}
						BlockPos neighbor = position.offset(x, y, z);
						if (!level.getBlockState(neighbor).isAir() && !selection.containsKey(neighbor)) {
							throw RegressionActionFailure.assertion("Connected Sable assembly has an unselected neighboring block at " + neighbor);
						}
					}
				}
			}
		}
	}

	private static boolean matchesCompleteSelection(ServerLevel level, ServerSubLevel subLevel, BlockPos anchor, Map<BlockPos, BlockState> selection) {
		AssemblyTransform transform = new AssemblyTransform(anchor, subLevel.getPlot().getCenterBlock(), 0, Rotation.NONE, level);
		Map<BlockPos, BlockState> expected = new LinkedHashMap<>();
		for (Map.Entry<BlockPos, BlockState> entry : selection.entrySet()) {
			BlockPos destination = transform.apply(entry.getKey());
			expected.put(destination, entry.getValue());
		}
		return SablePlotOccupancy.matchesExactly(subLevel, expected);
	}

	private static ListTag writeSelection(Map<BlockPos, BlockState> selection) {
		ListTag encoded = new ListTag();
		selection.forEach((position, state) -> {
			CompoundTag entry = new CompoundTag();
			entry.putLong(POSITION, position.asLong());
			entry.put(STATE, NbtUtils.writeBlockState(state));
			encoded.add(entry);
		});
		return encoded;
	}

	private static Set<UUID> itemIds(ServerLevel level, AABB bounds) {
		return level.getEntitiesOfClass(ItemEntity.class, bounds).stream().map(Entity::getUUID).collect(Collectors.toUnmodifiableSet());
	}

	private static Set<UUID> newTankItemIds(ServerLevel level, AABB bounds, Set<UUID> existing) {
		return level.getEntitiesOfClass(ItemEntity.class, bounds).stream()
				.filter(item -> !existing.contains(item.getUUID()) && item.getItem().getItem() instanceof TankBlockItem).map(Entity::getUUID)
				.collect(Collectors.toUnmodifiableSet());
	}

	private record Prepared(ResourceKey<Level> dimension, BlockPos anchor, BlockPos lower, int height, Map<BlockPos, BlockState> selection,
			Set<UUID> preCommandSubLevels, Set<UUID> preCommandItems, AABB sourceBounds, UUID resourceId) {
	}
}
