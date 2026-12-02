package net.p3pp3rf1y.devclientautomation.compat.sable;

import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import dev.ryanhcode.sable.sublevel.plot.PlotChunkHolder;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;

public final class SablePlotOccupancy {
	public static final int MAX_SELECTED_BLOCKS = SablePlotOccupancyVerifier.MAX_SELECTED_BLOCKS;

	private SablePlotOccupancy() {
	}

	public static boolean matchesExactly(ServerSubLevel subLevel, Map<BlockPos, BlockState> expected) {
		Collection<PlotChunkHolder> loadedChunks = subLevel.getPlot().getLoadedChunks();
		if (!SablePlotOccupancyVerifier.isWithinFixtureBounds(expected.size(), loadedChunks.size())) {
			return false;
		}
		List<SablePlotOccupancyVerifier.LoadedChunk> chunks = new ArrayList<>(loadedChunks.size());
		for (PlotChunkHolder holder : loadedChunks) {
			LevelChunk chunk = holder.getChunk();
			if (chunk == null) {
				return false;
			}
			LevelChunkSection[] sections = chunk.getSections();
			chunks.add(new SablePlotOccupancyVerifier.LoadedChunk() {
				@Override
				public ChunkPos position() {
					return holder.getPos();
				}

				@Override
				public int sectionCount() {
					return sections.length;
				}

				@Override
				public boolean sectionHasOnlyAir(int sectionIndex) {
					return sections[sectionIndex].hasOnlyAir();
				}

				@Override
				public int sectionY(int sectionIndex) {
					return chunk.getSectionYFromSectionIndex(sectionIndex);
				}

				@Override
				public BlockState blockState(int sectionIndex, int x, int y, int z) {
					return sections[sectionIndex].getBlockState(x, y, z);
				}
			});
		}
		return SablePlotOccupancyVerifier.matchesExactly(expected, chunks);
	}
}
