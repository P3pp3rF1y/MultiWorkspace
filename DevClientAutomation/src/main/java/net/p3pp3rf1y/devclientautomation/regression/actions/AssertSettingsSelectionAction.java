package net.p3pp3rf1y.devclientautomation.regression.actions;

import com.google.gson.JsonObject;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.p3pp3rf1y.sophisticatedcore.api.IStorageWrapper;
import net.p3pp3rf1y.sophisticatedcore.client.gui.SettingsScreen;
import net.p3pp3rf1y.sophisticatedcore.common.gui.SettingsContainerMenu;
import net.p3pp3rf1y.sophisticatedcore.common.gui.StorageContainerMenuBase;
import net.p3pp3rf1y.sophisticatedcore.linkedstorage.ILinkedStorageEndpointProvider;
import net.p3pp3rf1y.sophisticatedcore.linkedstorage.LinkedStorageEndpointData;
import net.p3pp3rf1y.sophisticatedcore.settings.SettingsHandler;
import net.p3pp3rf1y.sophisticatedcore.settings.itemdisplay.ItemDisplaySettingsCategory;
import net.p3pp3rf1y.sophisticatedcore.settings.itemdisplay.ItemDisplaySettingsTab;
import net.p3pp3rf1y.sophisticatedcore.settings.memory.MemorySettingsCategory;
import net.p3pp3rf1y.sophisticatedstorage.block.StorageLinkedStorageHostWrapper;

import javax.annotation.Nullable;

import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.function.Supplier;

public final class AssertSettingsSelectionAction extends TypedRegressionAction<AssertSettingsSelectionAction.Arguments> {
	static final String UNAVAILABLE = "unavailable";
	static final String ABSENT = "absent";

	public record Arguments(int slot, boolean display) {
	}
	public AssertSettingsSelectionAction() {
		super("assert.settingsSelection", "2", Set.of("minecraft:client", "sophisticatedcore"));
	}
	@Override
	protected Arguments parseArguments(JsonObject args, String description) {
		requireOnly(args, Set.of("slot", "display"), description);
		if (!args.has("display") || !args.get("display").isJsonPrimitive() || !args.getAsJsonPrimitive("display").isBoolean()) {
			throw new IllegalArgumentException(description + " requires boolean display");
		}
		return new Arguments(optionalNonNegativeInt(args, "slot", 0, description), args.get("display").getAsBoolean());
	}
	record MenuSample(String type, int containerId) {
		static MenuSample read(AbstractContainerMenu menu) {
			return new MenuSample(menu.getClass().getName(), menu.containerId);
		}
	}

	record ScreenSample(String type, Object menu, Object openTab) {
		static ScreenSample read(@Nullable Screen screen) {
			AbstractContainerMenu menu = screen instanceof AbstractContainerScreen<?> container ? container.getMenu() : null;
			return read(screen, menu);
		}

		static ScreenSample read(@Nullable Screen screen, @Nullable AbstractContainerMenu menu) {
			return new ScreenSample(screen == null ? ABSENT : screen.getClass().getName(), menu == null ? UNAVAILABLE : MenuSample.read(menu),
					screen instanceof SettingsScreen settings && settings.getSettingsTabControl() != null
							? settings.getSettingsTabControl().getOpenTab().map(tab -> tab.getClass().getName()).orElse(ABSENT)
							: UNAVAILABLE);
		}
	}

	private record SettingsSample(boolean memoryPresent, String memoryItem, boolean memoryDiamond, Object displaySelected, Object displayColorPresent,
			Object displayColor, boolean categoryCanDeselectSlots, boolean matched) {
	}

	private record SideSample(MenuSample playerMenu, String wrapperType, String endpointId, String groupId, Object settings) {
		boolean matched() {
			return settings instanceof SettingsSample sample && sample.matched();
		}
	}

	private record OverlaySample(boolean settingsTabApplicable, Object anySettingsTabOverlay, boolean storageMenuApplicable, Object memorizedDiamond,
			Object displayColorMatch, boolean matched) {
	}

	private record ClientSample(SideSample side, ScreenSample screen, OverlaySample overlay) {
	}

	private record Pair(int submissionOrdinal, int submissionTick, int consumptionOrdinal, int consumptionTick, SideSample server, ClientSample client) {
	}

	private record Pairs(int requestedSlot, int completedCount, Pair first, Pair latest) {
	}

	@Nullable
	private static IStorageWrapper wrapper(AbstractContainerMenu menu) {
		return menu instanceof SettingsContainerMenu<?> settings
				? settings.getStorageWrapper()
				: menu instanceof StorageContainerMenuBase<?> storage ? storage.getStorageWrapper() : null;
	}

	private static SettingsSample settingsSample(IStorageWrapper wrapper, Arguments args) {
		SettingsHandler settings = wrapper.getSettingsHandler();
		Optional<ItemStack> filter = settings.getTypeCategory(MemorySettingsCategory.class).getSlotFilterStack(args.slot(), false);
		boolean memory = filter.filter(stack -> stack.is(Items.DIAMOND)).isPresent();
		ItemDisplaySettingsCategory display = settings.getTypeCategory(ItemDisplaySettingsCategory.class);
		Boolean selected = memory ? display.getSlots().contains(args.slot()) : null;
		Optional<Integer> color = selected != null && selected == args.display() ? display.getSlotColor(args.slot()) : null;
		return new SettingsSample(filter.isPresent(),
				filter.map(stack -> Optional.ofNullable(BuiltInRegistries.ITEM.getKey(stack.getItem())).map(Object::toString).orElse(UNAVAILABLE))
						.orElse(ABSENT),
				memory, available(selected), color == null ? UNAVAILABLE : color.isPresent(),
				color == null ? UNAVAILABLE : color.<Object>map(value -> value).orElse(ABSENT), display.canDeselectSlots(),
				color != null && color.isPresent() == args.display());
	}

	private static Object available(@Nullable Boolean value) {
		return value == null ? UNAVAILABLE : value;
	}

	private static SideSample sideSample(AbstractContainerMenu menu, IStorageWrapper wrapper, @Nullable SettingsSample settings) {
		Optional<LinkedStorageEndpointData> endpoint = wrapper instanceof ILinkedStorageEndpointProvider provider
				? provider.getLinkedStorageEndpoint()
				: Optional.empty();
		String endpointId = endpoint.map(LinkedStorageEndpointData::endpointId).map(UUID::toString)
				.orElse(wrapper instanceof ILinkedStorageEndpointProvider ? ABSENT : UNAVAILABLE);
		Optional<UUID> group = endpoint.map(LinkedStorageEndpointData::groupId);
		if (group.isEmpty() && wrapper instanceof StorageLinkedStorageHostWrapper host) {
			group = host.getContentsUuid();
		}
		String groupId = group.map(UUID::toString).orElse(wrapper instanceof ILinkedStorageEndpointProvider ? ABSENT : UNAVAILABLE);
		return new SideSample(MenuSample.read(menu), wrapper.getClass().getName(), endpointId, groupId, settings == null ? UNAVAILABLE : settings);
	}

	private static OverlaySample overlaySample(AbstractContainerMenu playerMenu, IStorageWrapper wrapper, @Nullable Screen screen, Arguments arguments) {
		Boolean tabOverlay = null;
		Boolean memorizedDiamond = null;
		Boolean displayColorMatch = null;
		boolean overlay = true;
		boolean settingsApplicable = arguments.display() && screen instanceof SettingsScreen;
		if (arguments.display() && screen instanceof SettingsScreen settings) {
			tabOverlay = settings.getSettingsTabControl().children().stream().filter(ItemDisplaySettingsTab.class::isInstance)
					.map(ItemDisplaySettingsTab.class::cast).anyMatch(tab -> tab.getSlotOverlayColor(arguments.slot(), false).isPresent());
			overlay = tabOverlay;
		}
		if (playerMenu instanceof StorageContainerMenuBase<?> menu) {
			memorizedDiamond = menu.getMemorizedStackInSlot(arguments.slot()).filter(stack -> stack.is(Items.DIAMOND)).isPresent();
			boolean displayOverlay = !arguments.display() || wrapper.getSettingsHandler().getTypeCategory(ItemDisplaySettingsCategory.class)
					.getSlotColor(arguments.slot()).filter(color -> menu.getSlotOverlayColors(arguments.slot()).contains(color)).isPresent();
			if (arguments.display()) {
				displayColorMatch = displayOverlay;
			}
			overlay = overlay && memorizedDiamond && displayOverlay;
		}
		return new OverlaySample(settingsApplicable, available(tabOverlay), playerMenu instanceof StorageContainerMenuBase<?>, available(memorizedDiamond),
				available(displayColorMatch), overlay);
	}

	@Override
	protected RegressionActionExecution start(RegressionExecutionContext context, Arguments arguments) {
		return start(context, arguments, () -> context.minecraft().gui.screen());
	}

	RegressionActionExecution start(RegressionExecutionContext context, Arguments arguments, Supplier<Screen> activeScreen) {
		return new TickRegressionActionExecution(context) {
			@Nullable
			private CompletableFuture<SideSample> future;
			private int submissions;
			private int submissionTick;
			private int completed;
			@Nullable
			private Pair first;
			private int ticks;
			@Override
			public RegressionActionProgress tick() {
				if (ticks++ > 100) {
					return failAssertion("Memory/display settings did not persist on server and client");
				}
				if (future == null) {
					submissions++;
					submissionTick = context.coordinatorTicks();
					future = context.onServerResult(player -> {
						AbstractContainerMenu menu = player.containerMenu;
						IStorageWrapper wrapper = wrapper(menu);
						if (wrapper == null) {
							throw RegressionActionFailure.infrastructure("Settings or storage menu is not open on server");
						}
						return sideSample(menu, wrapper, settingsSample(wrapper, arguments));
					});
					return RegressionActionProgress.WAITING;
				}
				RegressionActionProgress progress = await(future);
				if (progress != RegressionActionProgress.PASSED) {
					return progress;
				}
				SideSample server = future.getNow(null);
				future = null;
				AbstractContainerMenu menu = context.minecraft().player.containerMenu;
				IStorageWrapper wrapper = wrapper(menu);
				if (wrapper == null) {
					return fail("Settings or storage menu is not open on client");
				}
				Screen screen = activeScreen.get();
				OverlaySample overlay = overlaySample(menu, wrapper, screen, arguments);
				SettingsSample settings = server.matched() ? settingsSample(wrapper, arguments) : null;
				ClientSample client = new ClientSample(sideSample(menu, wrapper, settings), ScreenSample.read(screen), overlay);
				Pair pair = new Pair(submissions, submissionTick, ++completed, context.coordinatorTicks(), server, client);
				if (first == null) {
					first = pair;
				}
				observe(arguments, new Pairs(arguments.slot(), completed, first, pair));
				if (server.matched() && client.side().matched() && overlay.matched()) {
					return RegressionActionProgress.PASSED;
				}
				return RegressionActionProgress.WAITING;
			}
		};
	}
}
