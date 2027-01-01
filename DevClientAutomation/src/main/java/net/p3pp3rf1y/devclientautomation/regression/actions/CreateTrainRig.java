package net.p3pp3rf1y.devclientautomation.regression.actions;

import com.simibubi.create.AllBlocks;
import com.simibubi.create.content.trains.station.StationBlockEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;

import java.util.UUID;

public record CreateTrainRig(ResourceKey<Level> dimension, BlockPos station, BlockPos bogey, UUID resourceId) {
	ServerLevel requireLevel(ServerPlayer player) {
		ServerLevel level = player.serverLevel();
		if (!level.dimension().equals(dimension)) {
			throw RegressionActionFailure.infrastructure("Player left the Create station fixture dimension");
		}
		return level;
	}

	static StationBlockEntity requireStation(ServerLevel level, BlockPos pos) {
		if (level.getBlockEntity(pos) instanceof StationBlockEntity station) {
			return station;
		}
		throw RegressionActionFailure.infrastructure("Create fixture station block entity is missing at " + pos);
	}

	ServerLevel requireCargoSpace(ServerPlayer player, BlockPos pos) {
		ServerLevel level = requireLevel(player);
		if (!level.hasChunkAt(pos) || !level.isEmptyBlock(pos) || !AllBlocks.SMALL_BOGEY.has(level.getBlockState(bogey))) {
			throw RegressionActionFailure.infrastructure("Create train fixture requires an unassembled bogey and vacant cargo space at " + pos);
		}
		return level;
	}
}
