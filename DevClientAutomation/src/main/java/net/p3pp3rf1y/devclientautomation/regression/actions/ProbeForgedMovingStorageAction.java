package net.p3pp3rf1y.devclientautomation.regression.actions;

import com.google.gson.JsonObject;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.network.PacketDistributor;
import net.p3pp3rf1y.sophisticatedcore.init.ModCoreDataComponents;
import net.p3pp3rf1y.sophisticatedcore.linkedstorage.ClientLinkedStorageContents;
import net.p3pp3rf1y.sophisticatedcore.linkedstorage.LinkedStorageEndpointData;
import net.p3pp3rf1y.sophisticatedcore.linkedstorage.LinkedStorageGroupManager;
import net.p3pp3rf1y.sophisticatedcore.linkedstorage.LinkedStorageGroupsSavedData;
import net.p3pp3rf1y.sophisticatedcore.linkedstorage.RequestLinkedStorageContentsPayload;
import net.p3pp3rf1y.sophisticatedstorage.item.StorageLinkedStorageResolver;
import net.p3pp3rf1y.sophisticatedstorageinmotion.entity.IMovingStorageEntity;

import javax.annotation.Nullable;

import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

public final class ProbeForgedMovingStorageAction extends TypedRegressionAction<ProbeForgedMovingStorageAction.Arguments> {
	public record Arguments(String ref) {
	}

	public ProbeForgedMovingStorageAction() {
		super("assert.movingForgedRejected", "2", Set.of("minecraft:client", "sophisticatedstorageinmotion"));
	}

	@Override
	protected Arguments parseArguments(JsonObject args, String description) {
		requireOnly(args, Set.of("ref"), description);
		return new Arguments(RegressionValueStore.requireName(requireString(args, "ref", description)));
	}

	@Override
	protected RegressionValueContract values(Arguments arguments) {
		return RegressionValueContract.consuming(arguments.ref(), RegressionValueTypes.MOVING_STORAGE);
	}

	@Override
	protected RegressionActionExecution start(RegressionExecutionContext context, Arguments arguments) {
		return new Execution(context, arguments);
	}

	private static final class Execution extends TickRegressionActionExecution {
		private final Arguments arguments;
		@Nullable
		private CompletableFuture<Void> future;
		@Nullable
		private UUID nonexistentGroup;
		private int requestTick = -1;

		private Execution(RegressionExecutionContext context, Arguments arguments) {
			super(context);
			this.arguments = arguments;
		}

		@Override
		public RegressionActionProgress tick() {
			if (future == null) {
				nonexistentGroup = UUID.randomUUID();
				future = context.onServer(player -> {
					Entity entity = context.values().require(arguments.ref(), MovingStorageEntityHandle.class).requireServer(player);
					IMovingStorageEntity moving = (IMovingStorageEntity) entity;
					ItemStack original = moving.getStorageItem();
					LinkedStorageEndpointData endpoint = original.get(ModCoreDataComponents.LINKED_STORAGE_ENDPOINT);
					if (endpoint == null) {
						throw new IllegalStateException("Linked carrier absent");
					}
					LinkedStorageGroupManager manager = LinkedStorageGroupsSavedData.get(player.serverLevel()).manager();
					ItemStack forged = original.copy();
					forged.set(ModCoreDataComponents.LINKED_STORAGE_ENDPOINT, new LinkedStorageEndpointData(endpoint.groupId(), UUID.randomUUID()));
					if (StorageLinkedStorageResolver.resolveServerCanonicalHost(forged).isPresent()) {
						throw new IllegalStateException("Forged endpoint ID resolved canonical contents");
					}
					forged.set(ModCoreDataComponents.LINKED_STORAGE_ENDPOINT, new LinkedStorageEndpointData(nonexistentGroup, UUID.randomUUID()));
					if (StorageLinkedStorageResolver.resolveServerCanonicalHost(forged).isPresent() || manager.resolveContents(nonexistentGroup).isPresent()
							|| forged.has(ModCoreDataComponents.STORAGE_UUID)) {
						throw new IllegalStateException("Forged group resolved or allocated ordinary storage");
					}
				});
				return RegressionActionProgress.WAITING;
			}
			if (!future.isDone()) {
				return RegressionActionProgress.WAITING;
			}
			RegressionActionProgress result = await(future);
			if (result != RegressionActionProgress.PASSED) {
				return result;
			}
			if (requestTick < 0) {
				if (ClientLinkedStorageContents.getContents(nonexistentGroup).isPresent()) {
					return fail("Forged group already has client contents");
				}
				PacketDistributor.sendToServer(new RequestLinkedStorageContentsPayload(nonexistentGroup, -1L));
				requestTick = context.minecraft().player.tickCount;
			}
			if (context.minecraft().player.tickCount - requestTick < 30) {
				return RegressionActionProgress.WAITING;
			}
			return ClientLinkedStorageContents.getContents(nonexistentGroup).isEmpty()
					? RegressionActionProgress.PASSED
					: fail("Unknown linked group preview populated client contents");
		}
	}
}
