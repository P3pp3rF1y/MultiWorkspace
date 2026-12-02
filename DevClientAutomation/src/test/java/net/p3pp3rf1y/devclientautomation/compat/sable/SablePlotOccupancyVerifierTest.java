package net.p3pp3rf1y.devclientautomation.compat.sable;

import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.util.AbstractList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SablePlotOccupancyVerifierTest {
	@BeforeAll
	static void bootStrapMinecraftRegistries() {
		SharedConstants.tryDetectVersion();
		Bootstrap.bootStrap();
	}

	@ParameterizedTest
	@CsvSource({"1,5,true", "1,6,false", "4,20,true", "4,21,false", "0,1,false", "5,1,false", "1,0,false"})
	void isWithinFixtureBoundsEnforcesSelectionAndChunkLimits(int selectedBlocks, int loadedChunks, boolean expected) {
		boolean withinBounds = SablePlotOccupancyVerifier.isWithinFixtureBounds(selectedBlocks, loadedChunks);

		assertEquals(expected, withinBounds);
	}

	@Test
	void matchesExactlyAcceptsOneBlockWithEmptyNeighborChunksAndSections() {
		BlockPos expectedPosition = new BlockPos(1, 2, 3);
		BlockState expectedState = Blocks.STONE.defaultBlockState();
		Map<BlockPos, BlockState> expected = Map.of(expectedPosition, expectedState);
		List<TestChunk> loaded = List.of(chunk(0, 0, section(0, expected), section(1, Map.of())), chunk(1, 0, section(0, Map.of())));

		boolean matches = SablePlotOccupancyVerifier.matchesExactly(expected, loaded);

		assertTrue(matches);
	}

	@Test
	void matchesExactlyAcceptsTwoBlocksAcrossSections() {
		BlockPos lower = new BlockPos(1, 15, 3);
		BlockPos upper = lower.above();
		Map<BlockPos, BlockState> expected = Map.of(lower, Blocks.STONE.defaultBlockState(), upper, Blocks.GOLD_BLOCK.defaultBlockState());
		List<TestChunk> loaded = List
				.of(chunk(0, 0, section(0, Map.of(lower, Blocks.STONE.defaultBlockState())), section(1, Map.of(upper, Blocks.GOLD_BLOCK.defaultBlockState()))));

		boolean matches = SablePlotOccupancyVerifier.matchesExactly(expected, loaded);

		assertTrue(matches);
	}

	@Test
	void matchesExactlyAcceptsTankColumnAndDirectSupport() {
		BlockPos support = new BlockPos(1, 1, 3);
		BlockPos lower = support.above();
		BlockPos upper = lower.above();
		Map<BlockPos, BlockState> expected = Map.of(support, Blocks.STONE.defaultBlockState(), lower, Blocks.GOLD_BLOCK.defaultBlockState(), upper,
				Blocks.GOLD_BLOCK.defaultBlockState());
		List<TestChunk> loaded = List.of(chunk(0, 0, section(0, expected)));

		boolean matches = SablePlotOccupancyVerifier.matchesExactly(expected, loaded);

		assertTrue(matches);
	}

	@Test
	void matchesExactlyAcceptsThreeTankSegmentsAndSupportAcrossSections() {
		BlockPos support = new BlockPos(1, 14, 3);
		BlockState tankState = Blocks.GOLD_BLOCK.defaultBlockState();
		Map<BlockPos, BlockState> expected = Map.of(support, Blocks.STONE.defaultBlockState(), support.above(), tankState, support.above(2), tankState,
				support.above(3), tankState);
		List<TestChunk> loaded = List.of(chunk(0, 0, section(0, Map.of(support, Blocks.STONE.defaultBlockState(), support.above(), tankState)),
				section(1, Map.of(support.above(2), tankState, support.above(3), tankState))));

		boolean matches = SablePlotOccupancyVerifier.matchesExactly(expected, loaded);

		assertTrue(matches);
	}

	@Test
	void matchesExactlyRejectsSelectionBeyondThreeTanksAndSupport() {
		BlockPos support = new BlockPos(1, 1, 3);
		BlockState state = Blocks.STONE.defaultBlockState();
		Map<BlockPos, BlockState> expected = Map.of(support, state, support.above(), state, support.above(2), state, support.above(3), state, support.above(4),
				state);
		List<TestChunk> loaded = List.of(chunk(0, 0, section(0, expected)));

		boolean matches = SablePlotOccupancyVerifier.matchesExactly(expected, loaded);

		assertFalse(matches);
	}

	@Test
	void matchesExactlyRejectsMissingExpectedHolder() {
		BlockPos expectedPosition = new BlockPos(1, 2, 3);
		BlockState expectedState = Blocks.STONE.defaultBlockState();
		Map<BlockPos, BlockState> expected = Map.of(expectedPosition, expectedState);

		boolean matches = SablePlotOccupancyVerifier.matchesExactly(expected, List.of());

		assertFalse(matches);
	}

	@Test
	void matchesExactlyRejectsMissingExpectedBlock() {
		Map<BlockPos, BlockState> expected = Map.of(new BlockPos(1, 2, 3), Blocks.STONE.defaultBlockState());
		List<TestChunk> loaded = List.of(chunk(0, 0, section(0, Map.of())));

		boolean matches = SablePlotOccupancyVerifier.matchesExactly(expected, loaded);

		assertFalse(matches);
	}

	@Test
	void matchesExactlyRejectsWrongStateAtExpectedPosition() {
		BlockPos expectedPosition = new BlockPos(17, 20, -1);
		Map<BlockPos, BlockState> expected = Map.of(expectedPosition, Blocks.GOLD_BLOCK.defaultBlockState());
		List<TestChunk> loaded = List.of(chunk(1, -1, section(1, Map.of(expectedPosition, Blocks.STONE.defaultBlockState()))));

		boolean matches = SablePlotOccupancyVerifier.matchesExactly(expected, loaded);

		assertFalse(matches);
	}

	@Test
	void matchesExactlyRejectsExtraNonAirBlockInExpectedSection() {
		BlockPos expectedPosition = new BlockPos(1, 2, 3);
		BlockPos extraPosition = new BlockPos(2, 2, 3);
		Map<BlockPos, BlockState> expected = Map.of(expectedPosition, Blocks.STONE.defaultBlockState());
		List<TestChunk> loaded = List
				.of(chunk(0, 0, section(0, Map.of(expectedPosition, Blocks.STONE.defaultBlockState(), extraPosition, Blocks.GOLD_BLOCK.defaultBlockState()))));

		boolean matches = SablePlotOccupancyVerifier.matchesExactly(expected, loaded);

		assertFalse(matches);
	}

	@Test
	void matchesExactlyRejectsExtraNonAirSectionInSameHolder() {
		BlockPos expectedPosition = new BlockPos(1, 2, 3);
		BlockPos extraPosition = new BlockPos(1, 18, 3);
		Map<BlockPos, BlockState> expected = Map.of(expectedPosition, Blocks.STONE.defaultBlockState());
		List<TestChunk> loaded = List.of(chunk(0, 0, section(0, expected), section(1, Map.of(extraPosition, Blocks.GOLD_BLOCK.defaultBlockState()))));

		boolean matches = SablePlotOccupancyVerifier.matchesExactly(expected, loaded);

		assertFalse(matches);
	}

	@Test
	void matchesExactlyRejectsExtraNonAirHolder() {
		BlockPos expectedPosition = new BlockPos(1, 2, 3);
		BlockState expectedState = Blocks.STONE.defaultBlockState();
		Map<BlockPos, BlockState> expected = Map.of(expectedPosition, expectedState);
		TestChunk expectedHolder = chunk(0, 0, section(0, expected));
		List<TestChunk> loaded = List.of(expectedHolder, chunk(1, 0, section(0, Map.of(new BlockPos(17, 2, 3), Blocks.GOLD_BLOCK.defaultBlockState()))));

		boolean matches = SablePlotOccupancyVerifier.matchesExactly(expected, loaded);

		assertFalse(matches);
	}

	@Test
	void matchesExactlyRejectsDuplicateHolders() {
		Map<BlockPos, BlockState> expected = Map.of(new BlockPos(1, 2, 3), Blocks.STONE.defaultBlockState());
		TestChunk holder = chunk(0, 0, section(0, expected));

		boolean matches = SablePlotOccupancyVerifier.matchesExactly(expected, List.of(holder, holder));

		assertFalse(matches);
	}

	@Test
	void matchesExactlyRejectsTooManyLoadedHolders() {
		Map<BlockPos, BlockState> expected = Map.of(new BlockPos(1, 2, 3), Blocks.STONE.defaultBlockState());
		List<TestChunk> loaded = List.of(chunk(0, 0, section(0, expected)), chunk(1, 0), chunk(2, 0), chunk(3, 0), chunk(4, 0), chunk(5, 0));

		boolean matches = SablePlotOccupancyVerifier.matchesExactly(expected, loaded);

		assertFalse(matches);
	}

	@Test
	void matchesExactlyRejectsOversizedCollectionsBeforeInspectingHolders() {
		Map<BlockPos, BlockState> expected = Map.of(new BlockPos(1, 2, 3), Blocks.STONE.defaultBlockState());
		List<SablePlotOccupancyVerifier.LoadedChunk> loaded = new AbstractList<>() {
			@Override
			public SablePlotOccupancyVerifier.LoadedChunk get(int index) {
				throw new AssertionError("Oversized collection must be rejected before inspecting a holder");
			}

			@Override
			public int size() {
				return 6;
			}
		};

		boolean matches = SablePlotOccupancyVerifier.matchesExactly(expected, loaded);

		assertFalse(matches);
	}

	private static TestChunk chunk(int x, int z, TestSection... sections) {
		return new TestChunk(new ChunkPos(x, z), List.of(sections));
	}

	private static TestSection section(int sectionY, Map<BlockPos, BlockState> blocks) {
		return new TestSection(sectionY, blocks);
	}

	private record TestChunk(ChunkPos position, List<TestSection> sections) implements SablePlotOccupancyVerifier.LoadedChunk {
		@Override
		public int sectionCount() {
			return sections.size();
		}

		@Override
		public boolean sectionHasOnlyAir(int sectionIndex) {
			return sections.get(sectionIndex).blocks().isEmpty();
		}

		@Override
		public int sectionY(int sectionIndex) {
			return sections.get(sectionIndex).sectionY();
		}

		@Override
		public BlockState blockState(int sectionIndex, int x, int y, int z) {
			TestSection section = sections.get(sectionIndex);
			return section.blocks().getOrDefault(new BlockPos(position.getMinBlockX() + x, (section.sectionY() << 4) + y, position.getMinBlockZ() + z),
					Blocks.AIR.defaultBlockState());
		}
	}

	private record TestSection(int sectionY, Map<BlockPos, BlockState> blocks) {
	}
}
