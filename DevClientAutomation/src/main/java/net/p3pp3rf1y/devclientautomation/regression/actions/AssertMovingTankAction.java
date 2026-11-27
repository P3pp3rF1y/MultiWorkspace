package net.p3pp3rf1y.devclientautomation.regression.actions;

import com.google.gson.JsonObject;
import net.minecraft.client.renderer.Rect2i;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.tags.EntityTypeTags;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.animal.equine.AbstractChestedHorse;
import net.minecraft.world.entity.animal.equine.Llama;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.p3pp3rf1y.sophisticatedcore.init.ModCoreDataComponents;
import net.p3pp3rf1y.sophisticatedcore.linkedstorage.LinkedStorageEndpointData;
import net.p3pp3rf1y.sophisticatedcore.linkedstorage.LinkedStorageGroupManager;
import net.p3pp3rf1y.sophisticatedcore.linkedstorage.LinkedStorageGroupsSavedData;
import net.p3pp3rf1y.sophisticatedstorage.block.StorageBlockEntity;
import net.p3pp3rf1y.sophisticatedstorage.block.TankBlockEntity;
import net.p3pp3rf1y.sophisticatedstorage.block.TankStorageWrapper;
import net.p3pp3rf1y.sophisticatedstorage.client.gui.TankScreen;
import net.p3pp3rf1y.sophisticatedstorage.common.gui.ITankMenu;
import net.p3pp3rf1y.sophisticatedstorage.common.gui.MovingTankContainerMenu;
import net.p3pp3rf1y.sophisticatedstorage.init.ModDataComponents;
import net.p3pp3rf1y.sophisticatedstorage.item.TankBlockItem;
import net.p3pp3rf1y.sophisticatedstorageinmotion.client.gui.MovingTankScreen;
import net.p3pp3rf1y.sophisticatedstorageinmotion.entity.IMovingStorageEntity;
import net.p3pp3rf1y.sophisticatedstorageinmotion.entity.StorageMinecart;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;

public final class AssertMovingTankAction extends TypedRegressionAction<AssertMovingTankAction.Arguments> {
	public record Arguments(String ref, int amount, int capacity, int upgrades, boolean present, boolean menu, int handCount, String role, String item,
			String locked) {
	}

	public AssertMovingTankAction() {
		super("assert.movingTank", "1", Set.of(CLIENT_CAPABILITY, "sophisticatedstorageinmotion"));
	}

	@Override
	protected Arguments parseArguments(JsonObject args, String description) {
		requireOnly(args, Set.of("ref", "amount", "capacity", "upgrades", "present", "menu", "handCount", "role", "item", "locked"), description);
		String role = optionalString(args, "role", "any", description);
		if (!Set.of("any", "unlinked", "primary", "secondary").contains(role))
			throw new IllegalArgumentException("Invalid tank role on " + description);
		return new Arguments(RegressionValueStore.requireName(requireString(args, "ref", description)), optionalNonNegativeInt(args, "amount", 0, description),
				optionalNonNegativeInt(args, "capacity", 32000, description), optionalNonNegativeInt(args, "upgrades", 0, description),
				optionalBoolean(args, "present", true, description), optionalBoolean(args, "menu", false, description),
				args.has("handCount") ? requireNonNegativeInt(args, "handCount", description) : -1, role, optionalString(args, "item", "", description),
				args.has("locked") ? Boolean.toString(optionalBoolean(args, "locked", false, description)) : "");
	}

	@Override
	protected RegressionValueContract values(Arguments args) {
		return RegressionValueContract.consuming(args.ref(), RegressionValueTypes.MOVING_STORAGE);
	}

	@Override
	protected RegressionActionExecution start(RegressionExecutionContext context, Arguments args) {
		return new TickRegressionActionExecution(context) {
			private CompletableFuture<Map<String, Object>> future;
			private int deadline = -1;

			@Override
			public RegressionActionProgress tick() {
				if (deadline < 0)
					deadline = context.coordinatorTicks() + 120;
				MovingStorageEntityHandle handle = context.values().require(args.ref(), MovingStorageEntityHandle.class);
				if (future == null)
					future = context.onServerResult(player -> {
						if (player.level().getEntity(handle.id()) == null)
							return Map.of("entityLoaded", false);
						IMovingStorageEntity moving = (IMovingStorageEntity) handle.requireServer(player);
						Map<String, Object> actual = new LinkedHashMap<>();
						actual.put("entityLoaded", true);
						if (moving instanceof StorageMinecart cart) {
							actual.put("cartAbovePlatform", cart.getY() >= context.standingPosition().getY());
							actual.put("cartY", cart.getY());
						}
						ItemStack stack = moving.getStorageItem();
						actual.put("present", stack.getItem() instanceof TankBlockItem);
						actual.put("handCount", player.getMainHandItem().getCount());
						actual.put("item", BuiltInRegistries.ITEM.getKey(stack.getItem()).toString());
						actual.put("locked", stack.getOrDefault(ModDataComponents.LOCKED, false));
						LinkedStorageEndpointData endpoint = stack.get(ModCoreDataComponents.LINKED_STORAGE_ENDPOINT);
						LinkedStorageGroupManager manager = LinkedStorageGroupsSavedData.get(player.level()).manager();
						actual.put("role",
								endpoint == null
										? "unlinked"
										: manager.isEndpointMember(endpoint.groupId(), endpoint.endpointId())
												? manager.isPrimaryEndpoint(endpoint.groupId(), endpoint.endpointId()) ? "primary" : "secondary"
												: "missing");
						if (endpoint != null) {
							String group = endpoint.groupId().toString();
							Object previous = context.getDiagnostic("tankGroup");
							actual.put("sameGroup", previous == null || previous.equals(group));
							context.putDiagnostic("tankGroup", group);
						}
						if (moving.getStorageHolder().getStorageWrapper() instanceof TankStorageWrapper tank) {
							actual.put("amount", tank.getTankFluidHandler().getFluidInTank(0).getAmount());
							actual.put("capacity", tank.getCapacity());
							actual.put("height", stack.getOrDefault(ModDataComponents.TANK_HEIGHT, 1));
							actual.put("upgrades", tank.getUpgradeHandler().getSlotWrappers().size());
						}
						return actual;
					});
				if (!future.isDone())
					return RegressionActionProgress.WAITING;
				Map<String, Object> actual;
				try {
					actual = new LinkedHashMap<>(future.join());
				} catch (RuntimeException e) {
					return fail(e.toString());
				}
				Map<String, Object> expected = new LinkedHashMap<>();
				expected.put("entityLoaded", true);
				expected.put("present", args.present());
				if (!args.role().equals("any"))
					expected.put("role", args.role());
				if (Set.of("primary", "secondary").contains(args.role()))
					expected.put("sameGroup", true);
				if (!args.item().isEmpty())
					expected.put("item", args.item());
				if (!args.locked().isEmpty())
					expected.put("locked", Boolean.parseBoolean(args.locked()));
				if (args.handCount() >= 0)
					expected.put("handCount", args.handCount());
				if (args.present()) {
					expected.put("amount", args.amount());
					expected.put("capacity", args.capacity());
					expected.put("height", 1);
					expected.put("upgrades", args.upgrades());
					Entity client = handle.findClient(context.minecraft());
					actual.put("clientPresent", client instanceof IMovingStorageEntity moving && moving.getStorageItem().getItem() instanceof TankBlockItem);
					expected.put("clientPresent", true);
					if (client instanceof StorageMinecart cart) {
						expected.put("cartAbovePlatform", true);
						expected.put("clientCartAbovePlatform", true);
						actual.put("clientCartAbovePlatform", cart.getY() >= context.standingPosition().getY());
						actual.put("clientCartY", cart.getY());
					}
					if (client instanceof IMovingStorageEntity moving && moving.getStorageHolder().getRenderBlockEntity() instanceof TankBlockEntity rendered) {
						actual.put("renderAmount", rendered.getStorageWrapper().getTankFluidHandler().getFluidInTank(0).getAmount());
						actual.put("renderCapacity", rendered.getRenderCapacity());
					}
					expected.put("renderAmount", args.amount());
					expected.put("renderCapacity", args.capacity());
				}
				if (args.menu()) {
					actual.put("tankScreen", context.minecraft().gui.screen() instanceof TankScreen<?>);
					expected.put("tankScreen", true);
					Entity client = handle.findClient(context.minecraft());
					if (client instanceof IMovingStorageEntity moving) {
						expected.put("menuTitle", client.getName().getString());
						actual.put("menuTitle", context.minecraft().gui.screen() == null ? "" : context.minecraft().gui.screen().getTitle().getString());
						expected.put("linkedIndicator",
								StorageBlockEntity.getLinkedStorageEndpointRole(moving.getStorageItem()).map(Enum::name).orElse("none"));
						actual.put("linkedIndicator",
								context.minecraft().gui.screen() instanceof MovingTankScreen screen
										? screen.getLinkedStorageEndpointRole().map(Enum::name).orElse("none")
										: "missing screen");
						if (client instanceof AbstractChestedHorse horse && context.minecraft().gui.screen() instanceof MovingTankScreen screen) {
							List<Slot> slots = screen.getMenu().getExtraSlots();
							boolean hasEquipmentSlot = horse.canUseSlot(EquipmentSlot.BODY)
									&& (horse.is(EntityTypeTags.CAN_WEAR_HORSE_ARMOR) || horse instanceof Llama)
									|| horse.canUseSlot(EquipmentSlot.SADDLE) && horse.is(EntityTypeTags.CAN_EQUIP_SADDLE);
							expected.put("extraSlots", hasEquipmentSlot ? 5 : 4);
							actual.put("extraSlots", slots.size());
							if (hasEquipmentSlot && slots.size() == 5) {
								Rect2i panel = screen.getHorseControlRectangle();
								Slot equipment = slots.get(4);
								expected.put("equipmentPosition", (panel.getX() + 8 - screen.getLeftX()) + "," + (panel.getY() + 42 - screen.getTopY()));
								actual.put("equipmentPosition", equipment.x + "," + equipment.y);
								expected.put("equipmentActive", true);
								actual.put("equipmentActive", equipment.isActive());
							}
							boolean fluidSlotsUnchanged = slots.size() >= 4;
							for (int index = 0; index < Math.min(4, slots.size()); index++) {
								fluidSlotsUnchanged &= slots.get(index).x == 32 + index % 2 * 21 && slots.get(index).y == 58 + index / 2 * 32;
							}
							expected.put("fluidSlotsUnchanged", true);
							actual.put("fluidSlotsUnchanged", fluidSlotsUnchanged);
						}
					}
					if (context.minecraft().player.containerMenu instanceof ITankMenu tank) {
						actual.put("menuAmount", tank.getFluid().getAmount());
						actual.put("menuCapacity", tank.getCapacity());
					}
					expected.put("menuAmount", args.amount());
					expected.put("menuCapacity", args.capacity());
					actual.put("menuIdentity", context.minecraft().player.containerMenu instanceof MovingTankContainerMenu menu
							&& menu.getEntity().filter(entity -> entity.getUUID().equals(handle.id())).isPresent());
					expected.put("menuIdentity", true);
				}
				observe(expected, actual);
				if (expected.entrySet().stream().allMatch(entry -> entry.getValue().equals(actual.get(entry.getKey()))))
					return RegressionActionProgress.PASSED;
				future = null;
				return context.coordinatorTicks() >= deadline ? failAssertion("Moving tank: " + expectedActual()) : RegressionActionProgress.WAITING;
			}
		};
	}
}
