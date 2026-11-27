package net.p3pp3rf1y.devclientautomation.regression.actions;

import com.google.gson.JsonObject;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.ItemContainerContents;
import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.fluids.SimpleFluidContent;
import net.neoforged.neoforge.transfer.item.ItemResource;
import net.neoforged.neoforge.transfer.transaction.Transaction;
import net.p3pp3rf1y.sophisticatedcore.init.ModCoreDataComponents;
import net.p3pp3rf1y.sophisticatedcore.upgrades.voiding.VoidType;
import net.p3pp3rf1y.sophisticatedcore.upgrades.voiding.VoidUpgradeItem;
import net.p3pp3rf1y.sophisticatedstorage.block.TankItemStorageWrapper;
import net.p3pp3rf1y.sophisticatedstorage.init.ModDataComponents;
import net.p3pp3rf1y.sophisticatedstorage.init.ModItems;
import net.p3pp3rf1y.sophisticatedstorage.item.TankBlockItem;
import net.p3pp3rf1y.sophisticatedstorageinmotion.item.MovingStorageItem;

import java.util.List;
import java.util.Set;
import java.util.concurrent.CompletableFuture;

public final class CreateTankItemAction extends TypedRegressionAction<CreateTankItemAction.Arguments> {
	public record Arguments(String item, int height, int amount, boolean upgraded, boolean containers, String fluid, String name, int slot, String vehicle,
			boolean overflowVoid) {
	}

	public CreateTankItemAction() {
		super("fixture.tank.item", "1", Set.of(CLIENT_CAPABILITY, "sophisticatedstorage"));
	}

	@Override
	protected Arguments parseArguments(JsonObject args, String description) {
		requireOnly(args, Set.of("item", "height", "amount", "upgraded", "containers", "fluid", "name", "slot", "vehicle", "overflowVoid"), description);
		int height = optionalPositiveInt(args, "height", 1, description);
		int slot = optionalNonNegativeInt(args, "slot", 0, description);
		if (height > 5 || slot > 35)
			throw new IllegalArgumentException(description + ": height must be 1..5 and slot 0..35");
		String vehicle = optionalString(args, "vehicle", "none", description);
		if (!Set.of("none", "boat", "minecart").contains(vehicle))
			throw new IllegalArgumentException("Invalid vehicle on " + description);
		return new Arguments(optionalString(args, "item", "sophisticatedstorage:gold_tank", description), height,
				optionalNonNegativeInt(args, "amount", 0, description), optionalBoolean(args, "upgraded", false, description),
				optionalBoolean(args, "containers", false, description), optionalString(args, "fluid", "minecraft:water", description),
				optionalString(args, "name", "Regression tank", description), slot, vehicle, optionalBoolean(args, "overflowVoid", false, description));
	}

	@Override
	protected RegressionActionExecution start(RegressionExecutionContext context, Arguments args) {
		return new TickRegressionActionExecution(context) {
			private CompletableFuture<Void> future;

			@Override
			public RegressionActionProgress tick() {
				if (future == null) {
					future = context.onServer(player -> {
						ItemStack stack = new ItemStack(BuiltInRegistries.ITEM.getOptional(Identifier.parse(args.item())).orElseThrow());
						if (!(stack.getItem() instanceof TankBlockItem)) {
							throw RegressionActionFailure.infrastructure("Not a native tank: " + args.item());
						}
						stack.set(ModDataComponents.TANK_HEIGHT, args.height());
						stack.set(ModCoreDataComponents.STORAGE_UUID, context.journal().createStorageIdentity());
						stack.set(DataComponents.CUSTOM_NAME, Component.literal(args.name()));
						if (args.amount() > 0) {
							FluidStack fluid = new FluidStack(BuiltInRegistries.FLUID.getOptional(Identifier.parse(args.fluid())).orElseThrow(), args.amount());
							fluid.set(DataComponents.CUSTOM_NAME, Component.literal("Regression fluid"));
							stack.set(ModCoreDataComponents.FLUID_CONTENTS, SimpleFluidContent.copyOf(fluid));
						}
						if (args.upgraded()) {
							stack.set(ModDataComponents.TANK_UPGRADES,
									ItemContainerContents.fromItems(List.of(new ItemStack(ModItems.STACK_UPGRADE_TIER_1.get()))));
						}
						if (args.overflowVoid()) {
							TankItemStorageWrapper wrapper = new TankItemStorageWrapper(stack);
							try (Transaction transaction = Transaction.openRoot()) {
								wrapper.getUpgradeHandler().insert(ItemResource.of(new ItemStack(ModItems.VOID_UPGRADE.get())), 1, transaction);
								transaction.commit();
							}
							wrapper.getUpgradeHandler().getTypeWrappers(VoidUpgradeItem.TYPE).forEach(upgrade -> {
								upgrade.getFilterLogic().setAllowList(false);
								upgrade.setVoidType(VoidType.STORAGE_OVERFLOW);
							});
						}
						// Empty buckets in output slots never autonomously change the prepared fluid amount.
						if (args.containers())
							stack.set(ModDataComponents.TANK_CONTAINERS, ItemContainerContents
									.fromItems(List.of(ItemStack.EMPTY, new ItemStack(Items.BUCKET, 2), ItemStack.EMPTY, new ItemStack(Items.BUCKET, 3))));
						if (!args.vehicle().equals("none")) {
							ItemStack moving = new ItemStack(BuiltInRegistries.ITEM
									.getOptional(Identifier.parse("sophisticatedstorageinmotion:storage_" + args.vehicle())).orElseThrow());
							MovingStorageItem.setStorageItem(moving, stack);
							stack = moving;
						}
						player.getInventory().setItem(args.slot(), stack);
						player.inventoryMenu.sendAllDataToRemote();
					});
				}
				return await(future);
			}
		};
	}
}
