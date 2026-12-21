package net.p3pp3rf1y.devclientautomation.regression.actions;

import com.google.gson.JsonObject;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.transfer.fluid.FluidResource;
import net.neoforged.neoforge.transfer.transaction.Transaction;
import net.p3pp3rf1y.sophisticatedbackpacks.backpack.BackpackItem;
import net.p3pp3rf1y.sophisticatedbackpacks.backpack.wrapper.BackpackWrapper;
import net.p3pp3rf1y.sophisticatedbackpacks.backpack.wrapper.IBackpackWrapper;
import net.p3pp3rf1y.sophisticatedcore.upgrades.tank.TankUpgradeItem;
import net.p3pp3rf1y.sophisticatedcore.upgrades.tank.TankUpgradeWrapper;
import org.jspecify.annotations.Nullable;

import java.util.Set;
import java.util.concurrent.CompletableFuture;

public final class FillOrientationBackpackAction extends TypedRegressionAction<Boolean> {
	static final Component FLUID_NAME = Component.literal("Regression fluid");

	public FillOrientationBackpackAction() {
		super("fixture.fillOrientationBackpack", "1", Set.of(CLIENT_CAPABILITY, "sophisticatedbackpacks"));
	}

	@Override
	protected Boolean parseArguments(JsonObject args, String description) {
		requireOnly(args, Set.of("gaseous"), description);
		return optionalBoolean(args, "gaseous", false, description);
	}

	@Override
	protected RegressionActionExecution start(RegressionExecutionContext context, Boolean gaseous) {
		return new TickRegressionActionExecution(context) {
			@Nullable
			private CompletableFuture<Void> fill;

			@Override
			public RegressionActionProgress tick() {
				if (fill == null) {
					fill = context.onServer(player -> {
						ItemStack backpack = player.getMainHandItem();
						if (!(backpack.getItem() instanceof BackpackItem)) {
							throw RegressionActionFailure.assertion("Orientation fixture needs a held backpack");
						}
						IBackpackWrapper wrapper = BackpackWrapper.fromStack(backpack);
						if (!(wrapper.getUpgradeHandler().getStackInSlot(0).getItem() instanceof TankUpgradeItem tankItem)) {
							throw RegressionActionFailure.assertion("Orientation fixture needs a tank item in upgrade slot 0");
						}
						// Direct fixture installation bypasses the menu's column-layout update. Complete
						// the initial layout of this empty backpack before it is opened or placed.
						int columns = tankItem.getInventoryColumnsTaken();
						if (wrapper.getColumnsTaken() != columns) {
							wrapper.setColumnsTaken(columns, false);
							wrapper.onContentsUpdated();
						}
						if (!(wrapper.getUpgradeHandler().getSlotWrappers().get(0) instanceof TankUpgradeWrapper tank) || tank.getAmount() != 0) {
							throw RegressionActionFailure.assertion("Orientation fixture needs an empty installed backpack tank in upgrade slot 0");
						}
						int amount = tank.getCapacity() * 2 / 5;
						FluidStack contents = new FluidStack((gaseous ? FluidOrientationFixtures.GASEOUS : FluidOrientationFixtures.ORIENTATION).get(), amount);
						contents.set(DataComponents.CUSTOM_NAME, FLUID_NAME);
						try (Transaction transaction = Transaction.openRoot()) {
							if (tank.insert(FluidResource.of(contents), amount, transaction, true) != amount) {
								throw RegressionActionFailure.assertion("Orientation fluid did not enter the installed tank");
							}
							transaction.commit();
						}
						player.inventoryMenu.broadcastFullState();
					});
				}
				return await(fill);
			}
		};
	}
}
