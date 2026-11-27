package net.p3pp3rf1y.devclientautomation.regression.actions;

import com.google.gson.JsonObject;
import com.simibubi.create.content.contraptions.ControlledContraptionEntity;
import com.simibubi.create.content.contraptions.IControlContraption.RotationMode;
import com.simibubi.create.content.contraptions.bearing.MechanicalBearingBlockEntity;
import com.simibubi.create.foundation.blockEntity.behaviour.scrollValue.ScrollValueBehaviour;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.phys.AABB;

import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.stream.Collectors;

public final class AssembleCreateTankAction extends TypedRegressionAction<AssembleCreateTankAction.Arguments> {
	public record Arguments(String ref, String saveAs) {
	}
	public AssembleCreateTankAction() {
		super("create.assembleTank", "1", Set.of(CLIENT_CAPABILITY, "sophisticatedstoragecreateintegration"));
	}
	@Override
	protected Arguments parseArguments(JsonObject args, String description) {
		requireOnly(args, Set.of("ref", "saveAs"), description);
		return new Arguments(RegressionValueStore.requireName(requireString(args, "ref", description)),
				RegressionValueStore.requireName(requireString(args, "saveAs", description)));
	}
	@Override
	protected RegressionValueContract values(Arguments args) {
		return RegressionValueContract.consuming(args.ref(), RegressionValueTypes.TANK_RIG)
				.and(RegressionValueContract.producing(args.saveAs(), RegressionValueTypes.MOUNTED_TANK));
	}
	@Override
	protected RegressionActionExecution start(RegressionExecutionContext context, Arguments args) {
		return new TickRegressionActionExecution(context) {
			private CompletableFuture<Void> future;
			@Override
			public RegressionActionProgress tick() {
				if (future == null)
					future = context.onServer(player -> {
						CreateTankRig rig = context.values().require(args.ref(), CreateTankRig.class);
						if (!(player.serverLevel().getBlockEntity(rig.bearing()) instanceof MechanicalBearingBlockEntity bearing))
							throw RegressionActionFailure.infrastructure("Fixture bearing missing");
						bearing.getBehaviour(ScrollValueBehaviour.TYPE).setValue(RotationMode.ROTATE_NEVER_PLACE.ordinal());
						AABB bounds = new AABB(rig.source()).inflate(rig.height() + 2);
						Set<UUID> existingDrops = player.serverLevel().getEntitiesOfClass(ItemEntity.class, bounds).stream().map(Entity::getUUID)
								.collect(Collectors.toSet());
						try {
							bearing.assemble();
						} finally {
							context.journal().recordNewItemDrops(player.serverLevel(), bounds, existingDrops);
							if (bearing.getMovedContraption() != null)
								context.journal().recordCreatedEntity(bearing.getMovedContraption());
						}
						ControlledContraptionEntity entity = bearing.getMovedContraption();
						if (entity == null)
							throw RegressionActionFailure.assertion("Bearing could not assemble tank fixture: " + bearing.getLastAssemblyException());
						if (!player.serverLevel().getEntitiesOfClass(ItemEntity.class, bounds, drop -> !existingDrops.contains(drop.getUUID())).isEmpty())
							throw RegressionActionFailure.assertion("Tank assembly unexpectedly produced item drops");
						context.values().put(args.saveAs(), MountedTankHandle.class, new MountedTankHandle(entity.getUUID(), rig));
					});
				return await(future);
			}
		};
	}
}
