package net.p3pp3rf1y.devclientautomation.regression.actions;

import com.google.gson.JsonObject;
import net.minecraft.client.gui.screens.inventory.ContainerScreen;
import net.neoforged.neoforge.client.event.ScreenEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.p3pp3rf1y.devclientautomation.input.VirtualInput;
import net.p3pp3rf1y.sophisticatedcore.client.gui.controls.TextBox;

import java.lang.reflect.Method;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

public final class AssertNoResultsRecolorAction extends TypedRegressionAction<AssertNoResultsRecolorAction.Arguments> {
	private static final int FIRST_COLOR = 0x3B81C6;
	private static final int REOPEN_COLOR = 0xCF5247;

	public AssertNoResultsRecolorAction() {
		super("assert.inventoryNoResultsRecolor", "1", Set.of(CLIENT_CAPABILITY, "sophisticatedinventoryinteractions"));
	}

	@Override
	protected Arguments parseArguments(JsonObject args, String description) {
		requireOnly(args, Set.of("ref", "previous"), description);
		return new Arguments(RegressionValueStore.requireName(requireString(args, "ref", description)),
				args.has("previous") ? RegressionValueStore.requireName(requireString(args, "previous", description)) : null);
	}

	public record Arguments(String ref, String previous) {
	}

	@Override
	protected RegressionValueContract values(Arguments arguments) {
		RegressionValueContract contract = RegressionValueContract.consuming(arguments.ref(), RegressionValueTypes.VANILLA_MENU);
		return arguments.previous() == null
				? contract
				: contract.and(RegressionValueContract.consuming(arguments.previous(), RegressionValueTypes.VANILLA_MENU));
	}

	private record Samples(int source, int fill) {
	}

	private static Runnable captureRememberedPhrase() {
		try {
			// This fixture also runs without an SII compile-time dependency.
			Class<?> memory = Class.forName("net.p3pp3rf1y.sophisticatedinventoryinteractions.client.SharedSearchPhraseMemory");
			Method setter = memory.getMethod("setSearchPhrase", String.class);
			String original = (String) memory.getMethod("getSearchPhrase").invoke(null);
			return () -> {
				try {
					setter.invoke(null, original);
				} catch (ReflectiveOperationException e) {
					throw new IllegalStateException("Cannot restore the shared inventory search phrase", e);
				}
			};
		} catch (ReflectiveOperationException e) {
			throw new IllegalStateException("Cannot capture the shared inventory search phrase", e);
		}
	}

	static final class SearchRestoration implements Runnable {
		private final BooleanSupplier originalScreenOpen;
		private final Runnable restoreWidget;
		private final Runnable restoreMemory;
		private boolean pending = true;

		SearchRestoration(BooleanSupplier originalScreenOpen, Runnable restoreWidget, Runnable restoreMemory) {
			this.originalScreenOpen = originalScreenOpen;
			this.restoreWidget = restoreWidget;
			this.restoreMemory = restoreMemory;
		}

		@Override
		public void run() {
			if (!pending) {
				return;
			}
			pending = false;
			try {
				if (originalScreenOpen.getAsBoolean()) {
					restoreWidget.run();
				}
			} finally {
				// The responder can update the shared value. Restore the separately captured value last.
				restoreMemory.run();
			}
		}
	}

	@Override
	protected RegressionActionExecution start(RegressionExecutionContext context, Arguments arguments) {
		return new TickRegressionActionExecution(context) {
			private ContainerScreen screen;
			private TextBox search;
			private SearchRestoration restoreSearch;
			private Consumer<ScreenEvent.Render.Post> paint;
			private CompletableFuture<Samples> readback;
			private int frames;
			private boolean filtering;
			private int x;
			private int y;

			@Override
			public RegressionActionProgress tick() {
				if (!(context.minecraft().gui.screen() instanceof ContainerScreen active)) {
					return fail("A real vanilla chest screen is not active");
				}
				boolean reopened = arguments.previous() != null;
				int expected = reopened ? REOPEN_COLOR : FIRST_COLOR;
				if (screen == null) {
					int activeId = active.getMenu().containerId;
					if (activeId != context.values().require(arguments.ref(), VanillaMenuHandle.class).containerId()) {
						return fail("Chest screen does not match the synchronized fixture menu");
					}
					if (reopened && context.values().require(arguments.previous(), VanillaMenuHandle.class).containerId() == activeId) {
						return fail("Reopened chest reused the previous menu identity");
					}
					if (!active.getMenu().getSlot(0).hasItem()) {
						return fail("No-results fixture requires a seeded chest");
					}
					search = active.children().stream().filter(TextBox.class::isInstance).map(TextBox.class::cast).findFirst().orElse(null);
					if (search == null) {
						return RegressionActionProgress.WAITING;
					}
					screen = active;
					String originalPhrase = search.getValue();
					restoreSearch = new SearchRestoration(() -> context.minecraft().gui.screen() == screen, () -> search.setValue(originalPhrase),
							captureRememberedPhrase());
					context.registerClientRestoration("chest-no-results-source-" + reopened, this::restoreFixture);
					// Opening a menu can already have filtered its slots using the remembered phrase.
					// Clear it through the real responder before taking the unfiltered top-left anchor.
					search.setValue("");
					x = screen.getMenu().getSlot(0).x;
					y = screen.getMenu().getSlot(0).y;
					int sx = screen.getLeftPos() + x;
					int sy = screen.getTopPos() + y;
					if (sx < 1 || sx + 1 >= context.minecraft().getWindow().getGuiScaledWidth() || sy < 2
							|| sy >= context.minecraft().getWindow().getGuiScaledHeight()) {
						return fail("Clearing the chest search did not restore an on-screen top-left slot: " + sx + ", " + sy);
					}
					paint = event -> {
						if (event.getScreen() == screen) {
							int sourceX = screen.getLeftPos() + x;
							int sourceY = screen.getTopPos() + y - 2;
							event.getGuiGraphics().fill(sourceX - 1, sourceY, sourceX + 2, sourceY + 1, 0xFF000000 | expected);
							frames++;
						}
					};
					NeoForge.EVENT_BUS.addListener(paint);
					VirtualInput.movePointer(0, 0);
					return RegressionActionProgress.WAITING;
				}
				if (screen != active || screen.getMenu() != context.minecraft().player.containerMenu) {
					return fail("Chest menu identity changed while sampling its label");
				}
				if (!filtering) {
					if (frames < 2) {
						return RegressionActionProgress.WAITING;
					}
					// Let production observe the hidden label and a completed source-patch frame
					// before starting the visible-label sample sequence.
					search.setValue("no_such_item_for_recolor_test");
					filtering = true;
					frames = 0;
					return RegressionActionProgress.WAITING;
				}
				if (frames < 5) {
					return RegressionActionProgress.WAITING;
				}
				if (readback == null) {
					int sx = screen.getLeftPos() + x;
					int sy = screen.getTopPos() + y;
					int width = context.minecraft().getWindow().getGuiScaledWidth();
					int height = context.minecraft().getWindow().getGuiScaledHeight();
					readback = RenderedFrame.read(context.minecraft(),
							frame -> new Samples(RenderedFrame.rgb(frame, width, height, sx, sy - 2), RenderedFrame.rgb(frame, width, height, sx - 1, sy)));
					return RegressionActionProgress.WAITING;
				}
				RegressionActionProgress status = await(readback);
				if (status != RegressionActionProgress.PASSED) {
					return status;
				}
				Samples samples = readback.join();
				if (samples.source() == expected && samples.fill() == expected) {
					observe(Map.of("menuId", screen.getMenu().containerId, "sourceRgb", expected), Map.of("labelFillRgb", samples.fill(), "frames", frames));
					restoreFixture();
					return RegressionActionProgress.PASSED;
				}
				if (frames >= 80) {
					return fail("Fenced recolor did not reach the label from its source: expected " + expected + ", got " + samples);
				}
				readback = null;
				return RegressionActionProgress.WAITING;
			}

			private void restoreFixture() {
				try {
					if (paint != null) {
						NeoForge.EVENT_BUS.unregister(paint);
						paint = null;
					}
				} finally {
					if (restoreSearch != null) {
						restoreSearch.run();
					}
				}
			}
		};
	}
}
