package net.p3pp3rf1y.devclientautomation.regression.actions;

import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;

import java.util.UUID;

public record CreateTankRig(ResourceKey<Level> dimension, BlockPos bearing, BlockPos source, int height, int mask, String axis, UUID contentsId) {
}
