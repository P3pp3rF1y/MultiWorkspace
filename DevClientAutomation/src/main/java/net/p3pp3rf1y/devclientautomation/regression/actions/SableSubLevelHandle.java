package net.p3pp3rf1y.devclientautomation.regression.actions;

import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;

import java.util.Set;
import java.util.UUID;

public record SableSubLevelHandle(ResourceKey<Level> parentDimension, UUID subLevelId, BlockPos anchor, BlockPos source, BlockPos destination,
		Set<UUID> preCommandItemIds, Set<UUID> preCommandSubLevelIds, Set<UUID> ownedTankItemIds) {
	public SableSubLevelHandle {
		preCommandItemIds = Set.copyOf(preCommandItemIds);
		preCommandSubLevelIds = Set.copyOf(preCommandSubLevelIds);
		ownedTankItemIds = Set.copyOf(ownedTankItemIds);
	}
}
