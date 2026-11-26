package net.p3pp3rf1y.devclientautomation.regression.actions;

import com.simibubi.create.content.contraptions.AbstractContraptionEntity;
import net.minecraft.server.level.ServerPlayer;

import java.util.UUID;

public record MountedTankHandle(UUID id, CreateTankRig rig) {
	public AbstractContraptionEntity requireServer(ServerPlayer player) {
		if (!player.level().dimension().equals(rig.dimension()) || !(player.serverLevel().getEntity(id) instanceof AbstractContraptionEntity entity))
			throw RegressionActionFailure.infrastructure("Mounted tank entity not loaded: " + id);
		return entity;
	}
}
