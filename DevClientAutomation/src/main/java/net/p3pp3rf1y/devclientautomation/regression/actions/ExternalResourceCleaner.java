package net.p3pp3rf1y.devclientautomation.regression.actions;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerPlayer;

import java.util.function.Consumer;

@FunctionalInterface
public interface ExternalResourceCleaner {
	void clean(ServerPlayer player, CompoundTag state, Consumer<CompoundTag> updateState);
}
