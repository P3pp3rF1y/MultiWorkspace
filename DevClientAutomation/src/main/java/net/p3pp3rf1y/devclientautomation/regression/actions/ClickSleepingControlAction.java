package net.p3pp3rf1y.devclientautomation.regression.actions;

import com.google.gson.JsonObject;
import net.minecraft.core.BlockPos;
import net.p3pp3rf1y.devclientautomation.input.VirtualInput;
import net.p3pp3rf1y.sophisticatedbackpacks.SophisticatedBackpacks;
import net.p3pp3rf1y.sophisticatedbackpacks.upgrades.sleeping.SleepingUpgradeTab;
import net.p3pp3rf1y.sophisticatedcore.client.gui.StorageScreenBase;
import net.p3pp3rf1y.sophisticatedcore.client.gui.controls.ToggleButton;
import net.p3pp3rf1y.sophisticatedcore.common.gui.UpgradeContainerBase;

import javax.annotation.Nullable;

import java.util.ArrayList;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;

public final class ClickSleepingControlAction extends TypedRegressionAction<ClickSleepingControlAction.Arguments> {
	public record Arguments(int upgrade, String control) {
	}

	public ClickSleepingControlAction() {
		super("menu.clickSleepingControl", "1", Set.of(CLIENT_CAPABILITY, SophisticatedBackpacks.MOD_ID));
	}

	@Override
	protected Arguments parseArguments(JsonObject args, String description) {
		requireOnly(args, Set.of("upgrade", "control"), description);
		String control = optionalString(args, "control", "action", description);
		if (!Set.of("action", "key").contains(control)) {
			throw new IllegalArgumentException("Unknown sleeping control on " + description);
		}
		return new Arguments(optionalNonNegativeInt(args, "upgrade", 0, description), control);
	}

	@Override
	protected RegressionActionExecution start(RegressionExecutionContext context, Arguments args) {
		return new TickRegressionActionExecution(context) {
			@Nullable
			private CompletableFuture<Void> snapshot;

			@Override
			public RegressionActionProgress tick() {
				if (snapshot == null) {
					snapshot = context.onServer(player -> {
						for (BlockPos pos : BlockPos.betweenClosed(context.target().offset(-3, 0, -3), context.target().offset(3, 0, 3))) {
							context.journal().recordBlock(player.serverLevel(), pos);
						}
					});
				}
				RegressionActionProgress progress = await(snapshot);
				if (progress != RegressionActionProgress.PASSED) {
					return progress;
				}
				if (!(context.minecraft().screen instanceof StorageScreenBase<?> screen)) {
					return fail("Storage screen is not active");
				}
				Map<Integer, UpgradeContainerBase<?, ?>> upgrades = screen.getMenu().getUpgradeContainers();
				UpgradeContainerBase<?, ?> upgrade = upgrades.get(args.upgrade());
				if (upgrade == null || !upgrade.isOpen()) {
					return fail("Requested sleeping tab is not open");
				}
				int index = new ArrayList<>(upgrades.keySet()).indexOf(args.upgrade()) + (screen.getMenu().getStorageWrapper().supportsItemContents() ? 1 : 0);
				if (!(screen.getUpgradeSettingsControl().children().get(index) instanceof SleepingUpgradeTab tab)) {
					return fail("Requested tab is not a sleeping upgrade");
				}
				ToggleButton<Boolean> button = args.control().equals("key") ? tab.getKeyInteractionButton() : tab.getDeployPackButton();
				int x = button.getX() + button.getWidth() / 2;
				int y = button.getY() + button.getHeight() / 2;
				if (tab.children().stream().filter(child -> child.isMouseOver(x, y)).findFirst().filter(child -> child == button).isEmpty()) {
					return fail("Virtual input did not hit the requested sleeping control");
				}
				if (!VirtualInput.click(screen, x, y, 0, 0)) {
					return fail("Sleeping control did not handle the click");
				}
				observe(args, Map.of("clicked", true));
				return RegressionActionProgress.PASSED;
			}
		};
	}
}
