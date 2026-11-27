package net.p3pp3rf1y.devclientautomation.regression.actions;

import com.google.gson.JsonObject;
import com.simibubi.create.AllBlocks;
import com.simibubi.create.content.contraptions.OrientedContraptionEntity;
import com.simibubi.create.content.contraptions.glue.SuperGlueEntity;
import com.simibubi.create.content.contraptions.mounted.CartAssembleRailType;
import com.simibubi.create.content.contraptions.mounted.CartAssemblerBlock;
import com.simibubi.create.content.contraptions.mounted.CartAssemblerBlockEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.vehicle.Minecart;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.properties.RailShape;
import net.minecraft.world.phys.AABB;
import net.p3pp3rf1y.sophisticatedstorage.block.TankBlockEntity;

import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.stream.Collectors;

public final class MountTankCartAction extends TypedRegressionAction<MountTankCartAction.Arguments> {
	public record Arguments(String saveAs) {
	}

	public MountTankCartAction() {
		super("fixture.create.mountTankCart", "1", Set.of(CLIENT_CAPABILITY, "sophisticatedstoragecreateintegration"));
	}

	@Override
	protected Arguments parseArguments(JsonObject args, String description) {
		requireOnly(args, Set.of("saveAs"), description);
		return new Arguments(RegressionValueStore.requireName(requireString(args, "saveAs", description)));
	}

	@Override
	protected RegressionValueContract values(Arguments args) {
		return RegressionValueContract.producing(args.saveAs(), RegressionValueTypes.MOUNTED_TANK);
	}

	@Override
	protected RegressionActionExecution start(RegressionExecutionContext context, Arguments args) {
		return new TickRegressionActionExecution(context) {
			private CompletableFuture<Void> future;

			@Override
			public RegressionActionProgress tick() {
				if (future == null) {
					future = context.onServer(player -> {
						ServerLevel level = player.serverLevel();
						BlockPos assemblerPos = context.target();
						BlockPos source = assemblerPos.above();
						if (!(level.getBlockEntity(source) instanceof TankBlockEntity tank)) {
							throw RegressionActionFailure.infrastructure("Place the tank above the cart assembler fixture");
						}
						int height = tank.getHeight();
						UUID storageId = tank.getStorageWrapper().getContentsUuid().orElseThrow();
						for (int index = 0; index < height; index++) {
							context.journal().recordBlock(level, source.above(index));
							if (index > 0) {
								SuperGlueEntity glue = new SuperGlueEntity(level, SuperGlueEntity.span(source.above(index - 1), source.above(index)));
								context.journal().recordCreatedEntity(glue);
								if (!level.addFreshEntity(glue)) {
									throw RegressionActionFailure.infrastructure("Could not add tank-column fixture glue");
								}
							}
						}
						context.journal().recordBlock(level, assemblerPos);
						context.journal().recordBlock(level, assemblerPos.west());
						level.setBlock(assemblerPos.west(), Blocks.REDSTONE_BLOCK.defaultBlockState(), 3);
						level.setBlock(assemblerPos, AllBlocks.CART_ASSEMBLER.getDefaultState().setValue(CartAssemblerBlock.RAIL_SHAPE, RailShape.EAST_WEST)
								.setValue(CartAssemblerBlock.RAIL_TYPE, CartAssembleRailType.REGULAR).setValue(CartAssemblerBlock.POWERED, true), 3);
						Minecart cart = new Minecart(level, assemblerPos.getX() + 0.5, assemblerPos.getY(), assemblerPos.getZ() + 0.5);
						context.journal().recordCreatedEntity(cart);
						if (!level.addFreshEntity(cart)) {
							throw RegressionActionFailure.infrastructure("Could not spawn the tank assembly cart");
						}
						if (!(level.getBlockEntity(assemblerPos) instanceof CartAssemblerBlockEntity assembler)) {
							throw RegressionActionFailure.infrastructure("Cart assembler fixture is missing");
						}
						AABB bounds = new AABB(source).inflate(height + 2);
						Set<UUID> existingDrops = level.getEntitiesOfClass(ItemEntity.class, bounds).stream().map(Entity::getUUID).collect(Collectors.toSet());
						try {
							assembler.tryAssemble(cart);
						} finally {
							context.journal().recordNewItemDrops(level, bounds, existingDrops);
							cart.getPassengers().forEach(context.journal()::recordCreatedEntity);
						}
						OrientedContraptionEntity entity = cart.getPassengers().stream().filter(OrientedContraptionEntity.class::isInstance)
								.map(OrientedContraptionEntity.class::cast).findFirst()
								.orElseThrow(() -> RegressionActionFailure.assertion("Cart assembler did not mount the tank"));
						CreateTankRig rig = new CreateTankRig(level.dimension(), assemblerPos, source, height, (1 << height) - 1, "y", storageId);
						context.values().put(args.saveAs(), MountedTankHandle.class, new MountedTankHandle(entity.getUUID(), rig));
					});
				}
				return await(future);
			}
		};
	}
}
