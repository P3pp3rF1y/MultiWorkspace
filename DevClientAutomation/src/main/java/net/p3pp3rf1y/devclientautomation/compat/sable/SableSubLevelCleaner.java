package net.p3pp3rf1y.devclientautomation.compat.sable;

import dev.ryanhcode.sable.api.SubLevelAssemblyHelper.AssemblyTransform;
import dev.ryanhcode.sable.api.sublevel.ServerSubLevelContainer;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import dev.ryanhcode.sable.sublevel.storage.SubLevelRemovalReason;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.BlockState;
import net.p3pp3rf1y.devclientautomation.DevClientAutomation;
import net.p3pp3rf1y.devclientautomation.regression.DisposableRuntime;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;

final class SableSubLevelCleaner {
	static final ResourceLocation TYPE = ResourceLocation.fromNamespaceAndPath(DevClientAutomation.MOD_ID, "sable_sub_level");
	private static final String DIMENSION = "dimension";
	private static final String SUB_LEVEL = "subLevel";
	private static final String ANCHOR = "anchor";
	private static final String SOURCE = "source";
	private static final String HEIGHT = "height";
	private static final String SELECTION = "selection";
	private static final String POSITION = "position";
	private static final String STATE = "state";
	private static final String CLEANED = "cleaned";

	private SableSubLevelCleaner() {
	}

	static void clean(ServerPlayer player, CompoundTag state, Consumer<CompoundTag> updateState) {
		if (!DisposableRuntime.isActive()) {
			throw new IllegalStateException("Sable cleanup requires an active launcher-owned disposable runtime");
		}
		try {
			if (state.getBoolean(CLEANED)) {
				return;
			}
			ResourceKey<Level> dimension = ResourceKey.create(Registries.DIMENSION, ResourceLocation.parse(requiredString(state, DIMENSION)));
			ServerLevel parent = player.server.getLevel(dimension);
			if (parent == null) {
				throw new IllegalStateException("Sable cleanup parent level is unavailable");
			}
			ServerSubLevelContainer container = ServerSubLevelContainer.getContainer(parent);
			if (container == null) {
				throw new IllegalStateException("Sable cleanup container is unavailable");
			}
			UUID ownedSubLevelId = state.getUUID(SUB_LEVEL);
			if (!(container.getSubLevel(ownedSubLevelId) instanceof ServerSubLevel subLevel)) {
				throw new IllegalStateException("Owned Sable sub-level is not loaded; its removal cannot be proven");
			}
			BlockPos anchor = BlockPos.of(requiredLong(state, ANCHOR));
			requiredLong(state, SOURCE);
			int height = state.getInt(HEIGHT);
			Map<BlockPos, BlockState> selection = readSelection(parent, state);
			if (height < 1 || selection.size() != height || !containsCompleteSelection(parent, subLevel, anchor, selection)) {
				throw new IllegalStateException("Loaded Sable sub-level does not match the journal-owned tank geometry");
			}
			// Removal is only proven in memory; the launcher must retire this disposable world after the run.
			container.removeSubLevel(subLevel, SubLevelRemovalReason.REMOVED);
			if (container.getSubLevel(ownedSubLevelId) != null) {
				throw new IllegalStateException("Owned Sable sub-level remains loaded after exact removal");
			}
			CompoundTag cleaned = state.copy();
			cleaned.putBoolean(CLEANED, true);
			updateState.accept(cleaned);
		} catch (RuntimeException e) {
			DisposableRuntime.quarantine();
			throw e;
		}
	}

	private static boolean containsCompleteSelection(ServerLevel parent, ServerSubLevel subLevel, BlockPos anchor, Map<BlockPos, BlockState> selection) {
		AssemblyTransform transform = new AssemblyTransform(anchor, subLevel.getPlot().getCenterBlock(), 0, Rotation.NONE, parent);
		Map<BlockPos, BlockState> expected = new LinkedHashMap<>();
		for (Map.Entry<BlockPos, BlockState> entry : selection.entrySet()) {
			BlockPos destination = transform.apply(entry.getKey());
			expected.put(destination, entry.getValue());
		}
		return SablePlotOccupancy.matchesExactly(subLevel, expected);
	}

	private static Map<BlockPos, BlockState> readSelection(ServerLevel level, CompoundTag state) {
		ListTag encoded = state.getList(SELECTION, 10);
		if (encoded.isEmpty()) {
			throw new IllegalStateException("Missing Sable cleanup state " + SELECTION);
		}
		if (encoded.size() > SablePlotOccupancy.MAX_SELECTED_BLOCKS) {
			throw new IllegalStateException("Sable cleanup selection exceeds the supported fixture bound");
		}
		Map<BlockPos, BlockState> selection = new LinkedHashMap<>();
		for (int index = 0; index < encoded.size(); index++) {
			CompoundTag entry = encoded.getCompound(index);
			if (!entry.contains(POSITION, 4) || !entry.contains(STATE, 10)) {
				throw new IllegalStateException("Malformed Sable cleanup selection");
			}
			BlockPos position = BlockPos.of(entry.getLong(POSITION));
			if (selection.put(position, NbtUtils.readBlockState(level.holderLookup(Registries.BLOCK), entry.getCompound(STATE))) != null) {
				throw new IllegalStateException("Duplicate Sable cleanup selection position");
			}
		}
		return selection;
	}

	private static String requiredString(CompoundTag state, String key) {
		String value = state.getString(key);
		if (value.isBlank()) {
			throw new IllegalStateException("Missing Sable cleanup state " + key);
		}
		return value;
	}

	private static long requiredLong(CompoundTag state, String key) {
		if (!state.contains(key, 4)) {
			throw new IllegalStateException("Missing Sable cleanup state " + key);
		}
		return state.getLong(key);
	}
}
