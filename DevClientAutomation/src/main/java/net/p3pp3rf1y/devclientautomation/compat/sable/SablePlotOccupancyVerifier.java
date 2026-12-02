package net.p3pp3rf1y.devclientautomation.compat.sable;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.state.BlockState;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

final class SablePlotOccupancyVerifier {
	static final int MAX_SELECTED_BLOCKS = 4;
	// Sable's expansion can include a selected block's chunk and its four horizontal neighbors.
	private static final int MAX_LOADED_CHUNKS_PER_SELECTED_BLOCK = 5;

	private SablePlotOccupancyVerifier() {
	}

	static boolean matchesExactly(Map<BlockPos, BlockState> expected, List<? extends LoadedChunk> loadedChunks) {
		if (!isWithinFixtureBounds(expected.size(), loadedChunks.size()) || expected.values().stream().anyMatch(BlockState::isAir)) {
			return false;
		}

		Set<BlockPos> remaining = new HashSet<>(expected.keySet());
		Set<Long> chunkPositions = new HashSet<>();
		for (LoadedChunk chunk : loadedChunks) {
			ChunkPos chunkPosition = chunk.position();
			if (!chunkPositions.add(chunkPosition.pack())) {
				return false;
			}

			for (int index = 0; index < chunk.sectionCount(); index++) {
				if (chunk.sectionHasOnlyAir(index)) {
					continue;
				}
				int sectionY = chunk.sectionY(index);
				if (!containsExpectedBlockInSection(remaining, chunkPosition, sectionY)
						|| !consumeSection(expected, remaining, chunkPosition, chunk, index, sectionY)) {
					return false;
				}
			}
		}
		return remaining.isEmpty();
	}

	static boolean isWithinFixtureBounds(int selectedBlocks, int loadedChunks) {
		return selectedBlocks > 0 && selectedBlocks <= MAX_SELECTED_BLOCKS && loadedChunks > 0
				&& loadedChunks <= selectedBlocks * MAX_LOADED_CHUNKS_PER_SELECTED_BLOCK;
	}

	private static boolean containsExpectedBlockInSection(Set<BlockPos> remaining, ChunkPos chunk, int sectionY) {
		return remaining.stream()
				.anyMatch(position -> position.getX() >> 4 == chunk.x() && position.getZ() >> 4 == chunk.z() && position.getY() >> 4 == sectionY);
	}

	private static boolean consumeSection(Map<BlockPos, BlockState> expected, Set<BlockPos> remaining, ChunkPos chunk, LoadedChunk loadedChunk,
			int sectionIndex, int sectionY) {
		int minX = chunk.getMinBlockX();
		int minY = sectionY << 4;
		int minZ = chunk.getMinBlockZ();
		for (int x = 0; x < 16; x++) {
			for (int y = 0; y < 16; y++) {
				for (int z = 0; z < 16; z++) {
					BlockState actual = loadedChunk.blockState(sectionIndex, x, y, z);
					if (actual.isAir()) {
						continue;
					}
					BlockPos position = new BlockPos(minX + x, minY + y, minZ + z);
					if (!actual.equals(expected.get(position)) || !remaining.remove(position)) {
						return false;
					}
				}
			}
		}
		return true;
	}

	interface LoadedChunk {
		ChunkPos position();

		int sectionCount();

		boolean sectionHasOnlyAir(int sectionIndex);

		int sectionY(int sectionIndex);

		BlockState blockState(int sectionIndex, int x, int y, int z);
	}
}
