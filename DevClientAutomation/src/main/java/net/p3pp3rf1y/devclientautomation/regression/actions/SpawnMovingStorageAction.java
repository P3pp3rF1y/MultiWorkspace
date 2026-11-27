package net.p3pp3rf1y.devclientautomation.regression.actions;

import com.google.gson.JsonObject;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.animal.equine.AbstractChestedHorse;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;
import net.p3pp3rf1y.sophisticatedstorageinmotion.entity.IMovingStorageEntity;
import net.p3pp3rf1y.sophisticatedstorageinmotion.entity.StorageBoat;
import net.p3pp3rf1y.sophisticatedstorageinmotion.entity.StorageMinecart;
import org.jspecify.annotations.Nullable;

import java.util.Set;
import java.util.concurrent.CompletableFuture;

public final class SpawnMovingStorageAction extends TypedRegressionAction<SpawnMovingStorageAction.Arguments> {
	public record Arguments(String kind, int offsetX, String storageItem, String saveAs, int storageSlot) {
	}

	public SpawnMovingStorageAction() {
		super("fixture.moving.spawn", "1", Set.of("minecraft:client", "sophisticatedstorageinmotion"));
	}

	@Override
	protected Arguments parseArguments(JsonObject args, String description) {
		requireOnly(args, Set.of("kind", "offsetX", "storageItem", "saveAs", "storageSlot"), description);
		String kind = requireString(args, "kind", description);
		if (!Set.of("boat", "minecart", "llama", "donkey", "mule", "trader_llama").contains(kind))
			throw new IllegalArgumentException(description + ": unsupported moving storage kind " + kind);
		int storageSlot = args.has("storageSlot") ? requireNonNegativeInt(args, "storageSlot", description) : -1;
		if (storageSlot > 35 || storageSlot >= 0 && args.has("storageItem"))
			throw new IllegalArgumentException("storageSlot must be 0..35 and excludes storageItem on " + description);
		return new Arguments(kind, optionalNonNegativeInt(args, "offsetX", 2, description),
				optionalString(args, "storageItem", "sophisticatedstorage:barrel", description),
				RegressionValueStore.requireName(requireString(args, "saveAs", description)), storageSlot);
	}

	@Override
	protected RegressionValueContract values(Arguments arguments) {
		return RegressionValueContract.producing(arguments.saveAs(), RegressionValueTypes.MOVING_STORAGE);
	}

	@Override
	protected RegressionActionExecution start(RegressionExecutionContext context, Arguments arguments) {
		return new Execution(context, arguments);
	}

	private static final class Execution extends TickRegressionActionExecution {
		private final Arguments arguments;
		@Nullable
		private CompletableFuture<Void> future;

		private Execution(RegressionExecutionContext context, Arguments arguments) {
			super(context);
			this.arguments = arguments;
		}

		@Override
		public RegressionActionProgress tick() {
			if (future == null) {
				future = context.onServer(player -> {
					BlockPos pos = context.target().east(arguments.offsetX() - 2);
					if (arguments.kind().equals("minecart")) {
						context.journal().recordBlock(player.level(), pos);
						player.level().setBlock(pos, Blocks.RAIL.defaultBlockState(), 3);
					} else if (arguments.kind().equals("boat") && player.level().getBlockState(pos.below()).isAir()) {
						context.journal().recordBlock(player.level(), pos.below());
						player.level().setBlock(pos.below(), Blocks.STONE.defaultBlockState(), 3);
					}
					IMovingStorageEntity moving;
					if (!arguments.kind().equals("boat") && !arguments.kind().equals("minecart")) {
						AbstractChestedHorse horse = switch (arguments.kind()) {
							case "donkey" -> EntityTypes.DONKEY.create(player.level(), EntitySpawnReason.COMMAND);
							case "mule" -> EntityTypes.MULE.create(player.level(), EntitySpawnReason.COMMAND);
							case "trader_llama" -> EntityTypes.TRADER_LLAMA.create(player.level(), EntitySpawnReason.COMMAND);
							default -> EntityTypes.LLAMA.create(player.level(), EntitySpawnReason.COMMAND);
						};
						if (horse == null)
							throw new IllegalStateException("Failed to create " + arguments.kind());
						horse.setTamed(true);
						horse.setNoAi(true);
						horse.snapTo(pos.getX() + 0.5, pos.getY(), pos.getZ() + 0.5, 0.0F, 0.0F);
						moving = (IMovingStorageEntity) horse;
					} else {
						moving = arguments.kind().equals("boat")
								? new StorageBoat(player.level(), pos.getX() + 0.5, pos.getY(), pos.getZ() + 0.5)
								: new StorageMinecart(player.level(), pos.getX() + 0.5, pos.getY(), pos.getZ() + 0.5);
						Item storageItem = BuiltInRegistries.ITEM.getOptional(Identifier.parse(arguments.storageItem()))
								.orElseThrow(() -> new IllegalArgumentException("Unknown storage item " + arguments.storageItem()));
						ItemStack storage = arguments.storageSlot() < 0
								? new ItemStack(storageItem)
								: player.getInventory().getItem(arguments.storageSlot()).copy();
						moving.getStorageHolder().setStorageItemFrom(storage, true);
					}
					Entity entity = (Entity) moving;
					context.journal().recordCreatedEntity(entity);
					if (!player.level().addFreshEntity(entity)) {
						throw new IllegalStateException("Failed to spawn moving storage " + arguments.kind());
					}
					context.values().put(arguments.saveAs(), MovingStorageEntityHandle.class, MovingStorageEntityHandle.of(entity));
				});
			}
			return await(future);
		}
	}
}
