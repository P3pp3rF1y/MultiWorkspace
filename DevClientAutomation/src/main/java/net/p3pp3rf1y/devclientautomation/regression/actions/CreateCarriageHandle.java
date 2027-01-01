package net.p3pp3rf1y.devclientautomation.regression.actions;

import com.simibubi.create.content.trains.entity.CarriageContraptionEntity;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;

import java.util.UUID;

public record CreateCarriageHandle(UUID id, ResourceKey<Level> dimension) {
	CarriageContraptionEntity requireServer(ServerPlayer player) {
		if (player.level().dimension().equals(dimension) && player.serverLevel().getEntity(id) instanceof CarriageContraptionEntity entity && entity.isAlive()
				&& entity.getContraption() != null) {
			return entity;
		}
		throw RegressionActionFailure.infrastructure("Create carriage entity not loaded: " + id);
	}
}
