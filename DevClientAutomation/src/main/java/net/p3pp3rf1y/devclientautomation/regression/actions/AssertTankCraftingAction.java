package net.p3pp3rf1y.devclientautomation.regression.actions;

import com.google.gson.JsonObject;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.item.ItemStack;
import net.p3pp3rf1y.sophisticatedstorageinmotion.item.MovingStorageItem;

import java.util.Set;
import java.util.concurrent.CompletableFuture;

public final class AssertTankCraftingAction extends TypedRegressionAction<AssertTankCraftingAction.Arguments> {
	public record Arguments(int sourceSlot, String result) {
	}

	public AssertTankCraftingAction() {
		super("assert.tankCrafting", "1", Set.of(CLIENT_CAPABILITY, "sophisticatedstorageinmotion"));
	}

	@Override
	protected Arguments parseArguments(JsonObject args, String description) {
		requireOnly(args, Set.of("sourceSlot", "result"), description);
		int slot = requireNonNegativeInt(args, "sourceSlot", description);
		if (slot > 35)
			throw new IllegalArgumentException("Source slot outside player inventory");
		return new Arguments(slot, requireString(args, "result", description));
	}

	@Override
	protected RegressionActionExecution start(RegressionExecutionContext context, Arguments args) {
		return new TickRegressionActionExecution(context) {
			private CompletableFuture<Void> future;
			private int deadline = -1;

			private boolean clientMatches(ItemStack result, ItemStack source) {
				if (!BuiltInRegistries.ITEM.getKey(result.getItem()).toString().equals(args.result()))
					return false;
				if (result.isEmpty())
					return true;
				ItemStack tank = result.getItem() instanceof MovingStorageItem ? MovingStorageItem.getStorageItem(result) : result;
				return ItemStack.isSameItemSameComponents(tank, source) && tank.getCount() == 1;
			}

			@Override
			public RegressionActionProgress tick() {
				if (deadline < 0)
					deadline = context.coordinatorTicks() + 100;
				if (!(context.minecraft().gui.screen() instanceof InventoryScreen))
					return fail("Player inventory crafting screen is not active");
				if (future == null)
					future = context.onServer(player -> {
						if (!clientMatches(player.inventoryMenu.getSlot(0).getItem(), player.getInventory().getItem(args.sourceSlot())))
							throw RegressionActionFailure.assertion(
									"Server crafting result lost native tank components or accepted a tall tank: " + player.inventoryMenu.getSlot(0).getItem());
					});
				RegressionActionProgress progress = await(future);
				if (progress != RegressionActionProgress.PASSED)
					return progress;
				if (clientMatches(context.minecraft().player.inventoryMenu.getSlot(0).getItem(),
						context.minecraft().player.getInventory().getItem(args.sourceSlot())))
					return RegressionActionProgress.PASSED;
				return context.coordinatorTicks() >= deadline
						? failAssertion("Client tank crafting result did not synchronize")
						: RegressionActionProgress.WAITING;
			}
		};
	}
}
