package net.p3pp3rf1y.devclientautomation.regression.actions;

import com.google.gson.JsonObject;
import com.simibubi.create.content.contraptions.ControlledContraptionEntity;
import com.simibubi.create.content.contraptions.StructureTransform;
import com.simibubi.create.content.contraptions.bearing.MechanicalBearingBlockEntity;
import com.simibubi.create.content.contraptions.glue.SuperGlueEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction.Axis;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.p3pp3rf1y.sophisticatedstorage.block.TankBlock;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.stream.Collectors;

public final class DisassembleCreateTankAction extends TypedRegressionAction<String> {
	public DisassembleCreateTankAction() {
		super("create.disassembleTank", "1", Set.of(CLIENT_CAPABILITY, "sophisticatedstoragecreateintegration"));
	}
	@Override
	protected String parseArguments(JsonObject args, String description) {
		requireOnly(args, Set.of("ref"), description);
		return RegressionValueStore.requireName(requireString(args, "ref", description));
	}
	@Override
	protected RegressionValueContract values(String ref) {
		return RegressionValueContract.consuming(ref, RegressionValueTypes.MOUNTED_TANK);
	}
	@Override
	protected RegressionActionExecution start(RegressionExecutionContext context, String ref) {
		return new TickRegressionActionExecution(context) {
			private CompletableFuture<Boolean> future;
			private int deadline = -1;
			@Override
			public RegressionActionProgress tick() {
				if (deadline < 0)
					deadline = context.coordinatorTicks() + 100;
				if (future == null)
					future = context.onServerResult(player -> {
						MountedTankHandle handle = context.values().require(ref, MountedTankHandle.class);
						if (!(handle.requireServer(player) instanceof ControlledContraptionEntity entity))
							throw RegressionActionFailure.infrastructure("Bearing disassembly requires a bearing contraption");
						if (!(player.serverLevel().getBlockEntity(handle.rig().bearing()) instanceof MechanicalBearingBlockEntity bearing))
							throw RegressionActionFailure.infrastructure("Bearing missing");
						if (bearing.getMovedContraption() != entity)
							return false;
						float angle = entity.getAngle(1);
						Axis axis = entity.getRotationAxis();
						StructureTransform transform = new StructureTransform(BlockPos.containing(entity.getAnchorVec().add(.5, .5, .5)),
								axis == Axis.X ? angle : 0, axis == Axis.Y ? angle : 0, axis == Axis.Z ? angle : 0);
						List<Map<String, Object>> tankPositions = new ArrayList<>();
						List<BlockPos> otherBlockPositions = new ArrayList<>();
						for (BlockPos local : entity.getContraption().getBlocks().keySet()) {
							BlockPos destination = transform.apply(local);
							context.journal().recordBlock(player.serverLevel(), destination);
							if (entity.getContraption().getBlocks().get(local).state().getBlock() instanceof TankBlock) {
								BlockPos visiblePosition = BlockPos.containing(entity.toGlobalVector(Vec3.atCenterOf(local), 1));
								tankPositions.add(Map.of("local", local.toShortString(), "visible", visiblePosition.toShortString(), "destination",
										destination.toShortString()));
								if (!visiblePosition.equals(destination))
									throw RegressionActionFailure
											.assertion("Tank disassembly destination differs from its rotated visible position: " + tankPositions);
							} else {
								otherBlockPositions.add(destination);
							}
						}
						context.putDiagnostic("tankDisassemblyPositions", tankPositions);
						AABB bounds = entity.getBoundingBox().inflate(handle.rig().height() + 2);
						Set<UUID> glueBefore = player.serverLevel().getEntitiesOfClass(SuperGlueEntity.class, bounds).stream().map(Entity::getUUID)
								.collect(Collectors.toSet());
						Set<UUID> dropsBefore = player.serverLevel().getEntitiesOfClass(ItemEntity.class, bounds).stream().map(Entity::getUUID)
								.collect(Collectors.toSet());
						try {
							bearing.disassemble();
						} finally {
							context.journal().recordNewItemDrops(player.serverLevel(), bounds, dropsBefore);
							player.serverLevel().getEntitiesOfClass(SuperGlueEntity.class, bounds, g -> !glueBefore.contains(g.getUUID()))
									.forEach(context.journal()::recordCreatedEntity);
						}
						if (!entity.isRemoved())
							throw RegressionActionFailure.assertion("Contraption survived bearing disassembly");
						for (BlockPos pos : otherBlockPositions) {
							if (player.serverLevel().getBlockState(pos).getBlock() instanceof TankBlock)
								throw RegressionActionFailure.assertion("Tank replaced another contraption block at " + pos.toShortString());
						}
						return true;
					});
				RegressionActionProgress progress = await(future.thenAccept(ready -> {
				}));
				if (progress != RegressionActionProgress.PASSED || future.join())
					return progress;
				future = null;
				return context.coordinatorTicks() >= deadline
						? failAssertion("Bearing did not reattach its loaded contraption")
						: RegressionActionProgress.WAITING;
			}
		};
	}
}
