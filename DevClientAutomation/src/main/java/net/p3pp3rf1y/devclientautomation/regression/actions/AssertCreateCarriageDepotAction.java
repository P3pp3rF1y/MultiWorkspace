package net.p3pp3rf1y.devclientautomation.regression.actions;

import com.google.gson.JsonObject;
import com.simibubi.create.content.contraptions.Contraption;
import com.simibubi.create.content.contraptions.MountedStorageManager;
import com.simibubi.create.content.logistics.depot.DepotBlockEntity;
import com.simibubi.create.content.trains.entity.CarriageContraptionEntity;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.BlockEntity;

import java.lang.reflect.Field;
import java.util.List;
import java.util.Map;
import java.util.Set;

public final class AssertCreateCarriageDepotAction extends TypedRegressionAction<AssertCreateCarriageDepotAction.Arguments> {
	private static final int CLIENT_WAIT_TICKS = 100;

	public record Arguments(String ref, ResourceLocation item) {
	}

	public AssertCreateCarriageDepotAction() {
		super("assert.createCarriageDepot", "1", Set.of(CLIENT_CAPABILITY, "create"));
	}

	@Override
	protected Arguments parseArguments(JsonObject args, String description) {
		requireOnly(args, Set.of("ref", "item"), description);
		return new Arguments(RegressionValueStore.requireName(requireString(args, "ref", description)),
				ResourceLocation.parse(requireString(args, "item", description)));
	}

	@Override
	protected RegressionValueContract values(Arguments args) {
		return RegressionValueContract.consuming(args.ref(), RegressionValueTypes.CARRIAGE);
	}

	@Override
	protected RegressionActionExecution start(RegressionExecutionContext context, Arguments args) {
		CreateCarriageHandle handle = context.values().require(args.ref(), CreateCarriageHandle.class);
		Item expected = CarriageDepot.requireItem(args.item());
		return new TickRegressionActionExecution(context) {
			private final int deadline = context.coordinatorTicks() + CLIENT_WAIT_TICKS;

			@Override
			public RegressionActionProgress tick() {
				ClientLevel level = context.minecraft().level;
				if (level != null && level.dimension().equals(handle.dimension())) {
					for (Entity entity : level.entitiesForRendering()) {
						if (!entity.getUUID().equals(handle.id())) {
							continue;
						}
						if (!(entity instanceof CarriageContraptionEntity carriage)) {
							return fail("Entity is not a client Create carriage: " + handle.id());
						}
						Contraption contraption = carriage.getContraption();
						if (contraption != null) {
							return checkDepot(contraption);
						}
					}
				}
				return pending("Client carriage is not tracked");
			}

			private RegressionActionProgress checkDepot(Contraption contraption) {
				MountedStorageManager manager = contraption.getStorage();
				if (!isBackingManager(contraption, manager)) {
					return failAssertion("Client carriage public storage is not its own spawn manager: " + handle.id());
				}
				List<CarriageDepot> depots = CarriageDepot.find(manager);
				if (depots.size() > 1) {
					return failAssertion("Expected one standard mounted depot on " + handle.id() + ", got " + depots.size());
				}
				if (depots.isEmpty()) {
					return pending("Could not find a standard mounted depot");
				}
				CarriageDepot depot = depots.getFirst();
				ItemStack stored = depot.storage().getItem();
				BlockEntity blockEntity = contraption.getBlockEntityClientSide(depot.pos());
				ItemStack rendered = blockEntity instanceof DepotBlockEntity virtualDepot ? virtualDepot.getHeldItem() : ItemStack.EMPTY;
				observe(args.item().toString(), Map.of("manager", stored.toString(), "virtualDepot", rendered.toString(), "virtualDepotPresent",
						blockEntity instanceof DepotBlockEntity));
				return stored.is(expected) && rendered.is(expected) ? RegressionActionProgress.PASSED : pending("Depot item did not converge");
			}

			private RegressionActionProgress pending(String detail) {
				return context.coordinatorTicks() < deadline ? RegressionActionProgress.WAITING : failAssertion(detail + " on " + handle.id());
			}
		};
	}

	private static boolean isBackingManager(Contraption contraption, MountedStorageManager manager) {
		// Compare identity against Create's spawn target without linking against the fix under test.
		try {
			Field storage = Contraption.class.getDeclaredField("storage");
			if (storage.getType() != MountedStorageManager.class || !storage.trySetAccessible()) {
				throw new IllegalAccessException("Unexpected field type or access: " + storage);
			}
			return manager == storage.get(contraption);
		} catch (ReflectiveOperationException | SecurityException e) {
			throw new RegressionActionFailure(RegressionActionFailure.Kind.INFRASTRUCTURE, "Cannot verify Create Contraption.storage identity", e);
		}
	}
}
