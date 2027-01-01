package net.p3pp3rf1y.devclientautomation.compat.create;

import com.simibubi.create.Create;
import com.simibubi.create.content.trains.entity.CarriageContraptionEntity;
import com.simibubi.create.content.trains.entity.RemoveTrainPacket;
import com.simibubi.create.content.trains.entity.Train;
import net.createmod.catnip.platform.CatnipServices;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.IEventBus;
import net.p3pp3rf1y.devclientautomation.regression.actions.RegressionMutationJournal;
import net.p3pp3rf1y.sophisticatedcore.compat.ICompat;

import java.util.UUID;

public final class CreateTrainRegressionCompat implements ICompat {
	public static final ResourceLocation TYPE = ResourceLocation.fromNamespaceAndPath("devclientautomation", "create_train");

	@Override
	public void init(IEventBus modBus) {
		RegressionMutationJournal.registerExternalResourceCleaner(TYPE, (player, state, update) -> clean(player, state));
	}

	@Override
	public void setup() {
		// The cleaner is registered during initialization for journal recovery.
	}

	public static void clean(ServerPlayer player, CompoundTag state) {
		UUID owner = state.getUUID("owner");
		if (!owner.equals(player.getUUID())) {
			throw new IllegalStateException("Create train journal owner does not match the recovery player");
		}
		if (!state.hasUUID("train")) {
			return;
		}
		UUID id = state.getUUID("train");
		Train train = Create.RAILWAYS.trains.get(id);
		if (train != null) {
			if (!owner.equals(train.owner)) {
				throw new IllegalStateException("Refusing to remove a Create train owned by another player: " + id);
			}
			train.leaveStation();
			Create.RAILWAYS.removeTrain(id);
			train.carriages.forEach(carriage -> carriage.forEachPresentEntity(CarriageContraptionEntity::discard));
		}
		CatnipServices.NETWORK.sendToAllClients(new RemoveTrainPacket(id));
		Create.RAILWAYS.markTracksDirty();
	}
}
