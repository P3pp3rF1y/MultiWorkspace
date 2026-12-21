package net.p3pp3rf1y.devclientautomation.regression.actions;

import com.google.gson.JsonObject;
import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.input.MouseButtonInfo;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.p3pp3rf1y.sophisticatedcore.api.IStorageWrapper;
import net.p3pp3rf1y.sophisticatedcore.client.gui.SettingsScreen;
import net.p3pp3rf1y.sophisticatedcore.client.gui.StorageScreenBase;
import net.p3pp3rf1y.sophisticatedcore.client.gui.StorageSettingsTab;
import net.p3pp3rf1y.sophisticatedcore.client.gui.UpgradeSettingsTabControl;
import net.p3pp3rf1y.sophisticatedcore.client.gui.controls.WidgetBase;
import net.p3pp3rf1y.sophisticatedcore.common.gui.SettingsContainerMenu;
import net.p3pp3rf1y.sophisticatedcore.linkedstorage.LinkedStorageGroupsSavedData;

import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

public final class ClickStorageSettingsAction extends TypedRegressionAction<ClickStorageSettingsAction.Arguments> {
	public record Arguments() {
	}

	public ClickStorageSettingsAction() {
		super("menu.clickStorageSettings", "1", Set.of("minecraft:client", "sophisticatedcore"));
	}

	@Override
	protected Arguments parseArguments(JsonObject args, String description) {
		requireOnly(args, Set.of(), description);
		return new Arguments();
	}

	@Override
	protected RegressionValueContract values(Arguments arguments) {
		return RegressionValueContract.producing("settings-group", RegressionValueTypes.UUID);
	}

	@Override
	protected RegressionActionExecution start(RegressionExecutionContext context, Arguments arguments) {
		return new TickRegressionActionExecution(context) {
			private UUID group;
			private Map<String, Object> dispatch;
			private CompletableFuture<ServerMenu> server;
			private ServerMenu lastServer;

			@Override
			public RegressionActionProgress tick() {
				if (dispatch == null) {
					if (!(context.minecraft().gui.screen() instanceof StorageScreenBase<?> screen)) {
						return fail("Storage inventory screen is not open");
					}
					group = screen.getMenu().getLinkedStorageGroupId().orElseThrow();
					context.values().put("settings-group", UUID.class, group);
					UpgradeSettingsTabControl control = screen.getUpgradeSettingsControl();
					double x = control.getX() + 8;
					double y = control.getY() + 12;
					Optional<StorageSettingsTab> tab = control.children().stream().filter(StorageSettingsTab.class::isInstance)
							.map(StorageSettingsTab.class::cast).findFirst();
					String tabBounds = tab.map(this::bounds).orElse("missing");
					String iconBounds = tab
							.flatMap(value -> value.children().stream().filter(WidgetBase.class::isInstance).map(WidgetBase.class::cast).findFirst())
							.map(this::bounds).orElse("missing");
					screen.mouseMoved(x, y);
					MouseButtonEvent event = new MouseButtonEvent(x, y, new MouseButtonInfo(InputConstants.MOUSE_BUTTON_LEFT, 0));
					boolean pressed = screen.mouseClicked(event, false);
					boolean released = screen.mouseReleased(event);
					dispatch = Map.of("x", x, "y", y, "tab", tabBounds, "icon", iconBounds, "pressed", pressed, "released", released);
				}
				Screen screen = context.minecraft().gui.screen();
				AbstractContainerMenu active = context.minecraft().player.containerMenu;
				boolean activeSettings = screen instanceof SettingsScreen settings && settings.getMenu() == active;
				MenuIdentity client = MenuIdentity.of(active);
				if (server == null) {
					UUID originalGroup = group;
					server = context.onServerResult(player -> {
						AbstractContainerMenu menu = player.containerMenu;
						boolean canonical = menu instanceof SettingsContainerMenu<?> settings && LinkedStorageGroupsSavedData.get(player.level()).manager()
								.resolveVirtualHost(originalGroup).filter(IStorageWrapper.class::isInstance).map(IStorageWrapper.class::cast)
								.filter(host -> host.getSettingsHandler() == settings.getStorageWrapper().getSettingsHandler()).isPresent();
						return new ServerMenu(MenuIdentity.of(menu), canonical);
					});
				}
				RegressionActionProgress progress = await(server);
				if (progress == RegressionActionProgress.PASSED) {
					lastServer = server.join();
					server = null;
				}
				observe(Map.of("settingsGroup", group.toString()), Map.of("dispatch", dispatch, "screen", screen == null ? "none" : screen.getClass().getName(),
						"activeSettings", activeSettings, "client", client.toString(), "server", lastServer == null ? "pending" : lastServer.toString()));
				if (progress != RegressionActionProgress.PASSED) {
					return progress;
				}
				return activeSettings && lastServer.canonical() && lastServer.menu().equals(client)
						? RegressionActionProgress.PASSED
						: RegressionActionProgress.WAITING;
			}

			private String bounds(WidgetBase widget) {
				return widget.getX() + "," + widget.getY() + " " + widget.getWidth() + "x" + widget.getHeight();
			}
		};
	}

	private record MenuIdentity(Class<?> type, int id) {
		private static MenuIdentity of(AbstractContainerMenu menu) {
			return new MenuIdentity(menu.getClass(), menu.containerId);
		}
	}

	private record ServerMenu(MenuIdentity menu, boolean canonical) {
	}
}
