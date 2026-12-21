package net.p3pp3rf1y.devclientautomation.regression.actions;

import com.google.gson.JsonObject;
import net.minecraft.client.Minecraft;
import net.minecraft.client.color.block.BlockTintSource;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.renderer.Rect2i;
import net.minecraft.client.renderer.block.FluidModel;
import net.minecraft.client.renderer.block.dispatch.BlockStateModel;
import net.minecraft.client.renderer.block.dispatch.BlockStateModelPart;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.resources.model.geometry.BakedQuad;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.util.RandomSource;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.ScreenEvent;
import net.neoforged.neoforge.client.fluid.FluidTintSource;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.fluids.FluidStack;
import net.p3pp3rf1y.devclientautomation.input.VirtualInput;
import net.p3pp3rf1y.sophisticatedbackpacks.backpack.BackpackBlockEntity;
import net.p3pp3rf1y.sophisticatedcore.client.gui.StorageScreenBase;
import net.p3pp3rf1y.sophisticatedcore.renderdata.RenderData;
import net.p3pp3rf1y.sophisticatedcore.renderdata.TankPosition;
import net.p3pp3rf1y.sophisticatedcore.upgrades.tank.TankInventoryControl;
import net.p3pp3rf1y.sophisticatedcore.upgrades.tank.TankUpgradeContainer;
import net.p3pp3rf1y.sophisticatedstorage.block.TankBlock;
import net.p3pp3rf1y.sophisticatedstorage.block.TankBlockEntity;
import org.jspecify.annotations.Nullable;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;

public final class AssertFluidOrientationAction extends TypedRegressionAction<AssertFluidOrientationAction.Arguments> {
	private static final int STORAGE_AMOUNT = 20_000;

	record Arguments(String view, String probe, boolean tagged) {
	}

	private record Samples(boolean upper, boolean lower) {
	}

	private record PixelReadback(int upper, int lower, Map<String, Object> gui) {
		Samples occupancy() {
			return new Samples(magenta(upper), magenta(lower));
		}
	}

	public AssertFluidOrientationAction() {
		super("assert.fluidOrientation", "1", Set.of(CLIENT_CAPABILITY, "sophisticatedbackpacks", "sophisticatedstorage"));
	}

	@Override
	protected Arguments parseArguments(JsonObject args, String description) {
		requireOnly(args, Set.of("view", "probe", "tagged"), description);
		String view = requireString(args, "view", description);
		String probe = optionalString(args, "probe", "orientation", description);
		boolean tagged = optionalBoolean(args, "tagged", false, description);
		if (!Set.of("gui", "mesh", "tank", "tankCamera").contains(view) || !Set.of("orientation", "gaseous", "empty").contains(probe)
				|| (probe.equals("empty") && !view.equals("tank")) || (tagged && !probe.equals("orientation"))) {
			throw new IllegalArgumentException("Invalid fluid orientation view or probe on " + description);
		}
		return new Arguments(view, probe, tagged);
	}

	@Override
	protected RegressionActionExecution start(RegressionExecutionContext context, Arguments args) {
		return new TickRegressionActionExecution(context) {
			private final int deadline = context.coordinatorTicks() + 120;
			@Nullable
			private CompletableFuture<Void> camera;
			@Nullable
			private CompletableFuture<List<Integer>> sourceLight;
			@Nullable
			private CompletableFuture<PixelReadback> frame;
			private Map<String, Object> guiCaptureState = Map.of();
			private boolean guiScreenshotAttempted;
			@Nullable
			private Consumer<ScreenEvent.Render.Post> guiRenderObserver;
			@Nullable
			private StorageScreenBase<?> observedScreen;
			private double pointerBeforeX;
			private double pointerBeforeY;
			private int offscreenRenders;

			@Override
			public RegressionActionProgress tick() {
				Minecraft mc = context.minecraft();
				BlockPos pos = context.target();
				if (args.view().equals("tankCamera")) {
					BlockPos feet = pos.north(4);
					if (camera == null) {
						camera = context.onServer(player -> {
							context.journal().recordBlock(player.level(), feet.below());
							player.level().setBlockAndUpdate(feet.below(), Blocks.STONE.defaultBlockState());
							player.teleportTo(player.level(), feet.getX() + .5, feet.getY(), feet.getZ() + .5, Set.of(), 0, 0, false);
							player.setDeltaMovement(Vec3.ZERO);
						});
					}
					RegressionActionProgress progress = await(camera);
					if (progress != RegressionActionProgress.PASSED) {
						return progress;
					}
					return mc.player != null && mc.player.blockPosition().equals(feet) && mc.gui.screen() == null
							? RegressionActionProgress.PASSED
							: waitForObservation("fixed north camera");
				}
				if (!SetFluidOrientationPackAction.tagsMatch(args.tagged())) {
					return waitForObservation("loaded fluid tags");
				}
				if (mc.level == null) {
					return waitForObservation("client level");
				}
				if (args.view().equals("mesh")) {
					return meshMatches(context, mc, pos, args)
							? RegressionActionProgress.PASSED
							: waitForObservation("baked fixture sprite bounds and free surface");
				}
				if (frame == null) {
					if (args.view().equals("gui")) {
						if (!(mc.gui.screen() instanceof StorageScreenBase<?> screen)
								|| !(screen.getMenu().getUpgradeContainers().get(0) instanceof TankUpgradeContainer tank)
								|| !contentsMatch(tank.getContents(), tank.getTankCapacity() * 2 / 5, args)) {
							return waitForObservation("live backpack tank menu contents");
						}
						if (!(screen.getUpgradeInventoryControl(0).orElse(null) instanceof TankInventoryControl control)) {
							observe(Map.of("columnsSynced", true, "tankInventoryControl", true),
									Map.of("columnsSynced", screen.getMenu().isUpgradeColumnCountSynced(), "columnsTaken", screen.getMenu().getColumnsTaken(),
											"tankContainer", true, "tankInventoryControl", false));
							return waitForObservation("live backpack tank inventory control");
						}
						if (guiRenderObserver == null) {
							observeGuiWithoutHover(mc, screen);
							return waitForObservation("backpack tank rendered after moving the pointer outside the GUI");
						}
						if (screen != observedScreen) {
							return fail("Backpack screen changed while observing the tank");
						}
						if (!isPointerOutsideGui(mc) || screen.getRawHoveredSlot() != null) {
							offscreenRenders = 0;
							VirtualInput.clearHover();
							return waitForObservation("off-screen pointer with no hovered slot");
						}
						if (offscreenRenders < 2) {
							return waitForObservation("backpack tank rendered after moving the pointer outside the GUI");
						}
						Rect2i bounds = control.getFluidBounds();
						int x = bounds.getX() + bounds.getWidth() / 2;
						int upperY = bounds.getY() + bounds.getHeight() / 5;
						int lowerY = bounds.getY() + bounds.getHeight() * 4 / 5;
						guiCaptureState = guiState(mc, screen, tank, bounds, context.coordinatorTicks(), offscreenRenders);
						Path failureImage = !guiScreenshotAttempted && context.coordinatorTicks() >= deadline - 100
								? mc.gameDirectory.toPath().resolve("screenshots/regression").resolve("fluid-tank-occlusion-" + UUID.randomUUID() + ".png")
								: null;
						frame = sampleGui(mc, bounds, x, upperY, lowerY, args.tagged(), failureImage);
					} else {
						if (!(mc.level.getBlockEntity(pos) instanceof TankBlockEntity tank) || tank.getHeight() != 3 || mc.gui.screen() != null
								|| !contentsMatch(tank.getStorageWrapper().getTankFluidHandler().getFluidInTank(0), STORAGE_AMOUNT, args)) {
							return waitForObservation("client three-segment tank contents");
						}
						Vec3 upper = mc.gameRenderer.projectPointToScreen(Vec3.atLowerCornerOf(pos).add(.5, 2.5, 2.51 / 16));
						Vec3 lower = mc.gameRenderer.projectPointToScreen(Vec3.atLowerCornerOf(pos).add(.5, .5, 2.51 / 16));
						int w = mc.getWindow().getGuiScaledWidth();
						int h = mc.getWindow().getGuiScaledHeight();
						if (Math.abs(upper.x) >= .9 || Math.abs(upper.y) >= .9 || Math.abs(lower.x) >= .9 || Math.abs(lower.y) >= .9) {
							return waitForObservation("on-screen tank sample points");
						}
						frame = sample(mc, (int) ((upper.x + 1) * w / 2), (int) ((1 - upper.y) * h / 2), (int) ((lower.x + 1) * w / 2),
								(int) ((1 - lower.y) * h / 2));
						sourceLight = context.onServerResult(player -> {
							List<Integer> lights = new ArrayList<>();
							for (int i = 0; i < 3; i++) {
								BlockPos segment = pos.above(i);
								BlockState state = player.level().getBlockState(segment);
								if (!(state.getBlock() instanceof TankBlock block)) {
									throw RegressionActionFailure.assertion("Missing tank segment at " + segment);
								}
								lights.add(block.getLightEmission(state, player.level(), segment));
							}
							return lights;
						});
					}
				}
				if (!frame.isDone() || (sourceLight != null && !sourceLight.isDone())) {
					return waitForObservation("fenced main-target readback");
				}
				PixelReadback pixels = frame.join();
				Samples lastFrame = pixels.occupancy();
				if (args.view().equals("gui")) {
					context.putDiagnostic("tankGuiStateAtCapture", guiCaptureState);
					context.putDiagnostic("tankGuiReadback", pixels.gui());
					if (pixels.gui().containsKey("screenshot") || pixels.gui().containsKey("screenshotError")) {
						guiScreenshotAttempted = true;
						context.putDiagnostic("tankGuiOcclusionFrame", Map.of("capture", guiCaptureState, "readback", pixels.gui()));
					}
				}
				boolean empty = args.probe().equals("empty");
				Samples expected = new Samples(args.tagged(), !empty && !args.tagged());
				List<Integer> expectedLight = empty ? List.of(0, 0, 0) : args.tagged() ? List.of(0, 10, 10) : List.of(10, 10, 0);
				List<Integer> light = sourceLight == null ? List.of() : sourceLight.join();
				observe(Map.of("sprite", expected.toString(), "sourceLight", sourceLight == null ? List.of() : expectedLight),
						Map.of("sprite", lastFrame.toString(), "sourceLight", light));
				if (expected.equals(lastFrame) && (sourceLight == null || light.equals(expectedLight))) {
					restoreGuiPointer();
					return RegressionActionProgress.PASSED;
				}
				frame = null;
				return waitForObservation("production sprite occupancy and source light");
			}

			private RegressionActionProgress waitForObservation(String description) {
				return context.coordinatorTicks() >= deadline ? failAssertion(description + ": " + expectedActual()) : RegressionActionProgress.WAITING;
			}

			private void observeGuiWithoutHover(Minecraft mc, StorageScreenBase<?> screen) {
				observedScreen = screen;
				pointerBeforeX = mc.mouseHandler.getScaledXPos(mc.getWindow());
				pointerBeforeY = mc.mouseHandler.getScaledYPos(mc.getWindow());
				context.putDiagnostic("tankGuiPointerBeforeMove", List.of(pointerBeforeX, pointerBeforeY));
				guiRenderObserver = event -> {
					if (event.getScreen() == screen) {
						GuiGraphicsExtractor graphics = event.getGuiGraphics();
						if (graphics.mouseX() < 0 && graphics.mouseY() < 0 && screen.getRawHoveredSlot() == null) {
							offscreenRenders++;
						} else {
							offscreenRenders = 0;
						}
					}
				};
				context.registerClientRestoration("fluid-orientation-pointer-" + UUID.randomUUID(), this::restoreGuiPointer);
				NeoForge.EVENT_BUS.addListener(guiRenderObserver);
				VirtualInput.clearHover();
			}

			private void restoreGuiPointer() {
				if (guiRenderObserver != null) {
					NeoForge.EVENT_BUS.unregister(guiRenderObserver);
					guiRenderObserver = null;
					if (context.minecraft().gui.screen() == observedScreen) {
						VirtualInput.movePointer(pointerBeforeX, pointerBeforeY);
					}
				}
			}
		};
	}

	private static boolean isPointerOutsideGui(Minecraft mc) {
		return mc.mouseHandler.getScaledXPos(mc.getWindow()) < 0 && mc.mouseHandler.getScaledYPos(mc.getWindow()) < 0;
	}

	private static boolean contentsMatch(FluidStack fluid, int expectedAmount, Arguments args) {
		return args.probe().equals("empty")
				? fluid.isEmpty()
				: !fluid.isEmpty() && fluid.getAmount() == expectedAmount
						&& fluid.getFluid() == (args.probe().equals("gaseous") ? FluidOrientationFixtures.GASEOUS : FluidOrientationFixtures.ORIENTATION).get()
						&& FillOrientationBackpackAction.FLUID_NAME.equals(fluid.get(DataComponents.CUSTOM_NAME));
	}

	private static boolean meshMatches(RegressionExecutionContext context, Minecraft mc, BlockPos pos, Arguments args) {
		if (!(mc.level.getBlockEntity(pos) instanceof BackpackBlockEntity backpack)) {
			return false;
		}
		Map<TankPosition, RenderData.TankRenderData> tanks = backpack.getBackpackWrapper().getRenderDataHandler().getTankRenderData();
		if (tanks.size() != 1) {
			return false;
		}
		RenderData.TankRenderData tank = tanks.values().iterator().next();
		FluidStack contents = tank.getFluid().orElse(FluidStack.EMPTY);
		int amount = contents.getAmount();
		if (Math.abs(tank.fillRatio() - .4f) > .001 || !contentsMatch(contents, amount, args)) {
			return false;
		}
		BlockState state = mc.level.getBlockState(pos);
		BlockStateModel model = mc.getModelManager().getBlockStateModelSet().get(state);
		TextureAtlasSprite sprite = mc.getModelManager().getFluidStateModelSet().get(contents.getFluid().defaultFluidState()).stillMaterial().sprite();
		Map<String, Object> meshInput = Map.of("model", System.identityHashCode(model), "amount", amount, "fillRatio", tank.fillRatio(), "components",
				contents.getComponents().toString());
		Object original = context.getDiagnostic("orientationMeshInput");
		if (original == null && !args.tagged()) {
			context.putDiagnostic("orientationMeshInput", meshInput);
		} else if (!meshInput.equals(original)) {
			throw RegressionActionFailure.assertion("Placed backpack model or fluid input changed during tag reload");
		}
		List<BlockStateModelPart> parts = new ArrayList<>();
		model.collectParts(mc.level, pos, state, RandomSource.create(42), parts);
		List<BakedQuad> quads = new ArrayList<>();
		for (BlockStateModelPart part : parts) {
			quads.addAll(part.getQuads(null));
			for (Direction direction : Direction.values()) {
				quads.addAll(part.getQuads(direction));
			}
		}
		List<BakedQuad> fixture = quads.stream().filter(q -> q.materialInfo().sprite() == sprite).toList();
		float min = Float.POSITIVE_INFINITY;
		float max = Float.NEGATIVE_INFINITY;
		for (BakedQuad quad : fixture) {
			min = Math.min(min, Math.min(Math.min(quad.position0().y(), quad.position1().y()), Math.min(quad.position2().y(), quad.position3().y())));
			max = Math.max(max, Math.max(Math.max(quad.position0().y(), quad.position1().y()), Math.max(quad.position2().y(), quad.position3().y())));
		}
		// Both tank fluid models span 1.5..7.5 model pixels. The unchanged 40% fill should be partial.
		float surface = args.tagged() ? min : max;
		Direction edge = args.tagged() ? Direction.DOWN : Direction.UP;
		return (args.tagged() ? Math.abs(max - 7.5f / 16) < .001 : Math.abs(min - 1.5f / 16) < .001) && surface > 1.5f / 16 && surface < 7.5f / 16
				&& fixture.stream().anyMatch(quad -> quad.direction() == edge && Math.abs(quad.position0().y() - surface) < .001);
	}

	private static CompletableFuture<PixelReadback> sample(Minecraft mc, int upperX, int upperY, int lowerX, int lowerY) {
		int w = mc.getWindow().getGuiScaledWidth();
		int h = mc.getWindow().getGuiScaledHeight();
		return RenderedFrame.read(mc,
				image -> new PixelReadback(RenderedFrame.rgb(image, w, h, upperX, upperY), RenderedFrame.rgb(image, w, h, lowerX, lowerY), Map.of()));
	}

	private static Map<String, Object> guiState(Minecraft mc, StorageScreenBase<?> screen, TankUpgradeContainer tank, Rect2i bounds, int tick,
			int offscreenRenders) {
		FluidStack contents = tank.getContents();
		FluidState state = contents.getFluid().defaultFluidState();
		FluidModel model = mc.getModelManager().getFluidStateModelSet().get(state);
		TextureAtlasSprite sprite = model.stillMaterial().sprite();
		BlockTintSource tint = model.tintSource();
		int color = tint instanceof FluidTintSource stackTint ? stackTint.colorAsStack(contents) : tint != null ? tint.color(state.createLegacyBlock()) : -1;
		int capacity = tank.getTankCapacity();
		int fillHeight = (int) (bounds.getHeight() * ((float) contents.getAmount() / capacity));
		double mouseX = mc.mouseHandler.getScaledXPos(mc.getWindow());
		double mouseY = mc.mouseHandler.getScaledYPos(mc.getWindow());
		Slot hovered = screen.getRawHoveredSlot();
		Map<String, Object> slot = hovered == null
				? Map.of()
				: Map.of("index", hovered.index, "position", List.of(hovered.x + screen.getGuiLeft(), hovered.y + screen.getGuiTop()), "stack",
						hovered.getItem().toString());
		return Map.of("tick", tick, "menuId", screen.getMenu().containerId, "control",
				List.of(bounds.getX(), bounds.getY(), bounds.getWidth(), bounds.getHeight()), "guiOrigin", List.of(screen.getGuiLeft(), screen.getGuiTop()),
				"fluid", contents.toString(), "nameComponent", String.valueOf(contents.get(DataComponents.CUSTOM_NAME)), "tank",
				Map.of("amount", contents.getAmount(), "capacity", capacity, "fillHeight", fillHeight), "pointer",
				Map.of("scaled", List.of(mouseX, mouseY), "slot", slot, "offscreenRenders", offscreenRenders), "sprite",
				Map.of("id", sprite.contents().name().toString(), "atlas", sprite.atlasLocation().toString(), "size",
						List.of(sprite.contents().width(), sprite.contents().height()), "uv",
						List.of(sprite.getU0(), sprite.getV0(), sprite.getU1(), sprite.getV1()), "tintArgb", argbHex(color)));
	}

	private static CompletableFuture<PixelReadback> sampleGui(Minecraft mc, Rect2i bounds, int x, int upperY, int lowerY, boolean tagged,
			@Nullable Path failureImage) {
		int w = mc.getWindow().getGuiScaledWidth();
		int h = mc.getWindow().getGuiScaledHeight();
		return RenderedFrame.read(mc, image -> {
			int upper = RenderedFrame.argb(image, w, h, x, upperY);
			int lower = RenderedFrame.argb(image, w, h, x, lowerY);
			int hits = 0;
			int firstRow = -1;
			int lastRow = -1;
			List<String> centerColumn = new ArrayList<>();
			int top = Math.max(0, bounds.getY() - 2);
			int bottom = Math.min(h, bounds.getY() + bounds.getHeight() + 2);
			int left = Math.max(0, bounds.getX() - 2);
			int right = Math.min(w, bounds.getX() + bounds.getWidth() + 2);
			for (int y = top; y < bottom; y++) {
				if ((y - top) % 4 == 0) {
					centerColumn.add(argbHex(RenderedFrame.argb(image, w, h, x, y)));
				}
				for (int sampleX = left; sampleX < right; sampleX++) {
					if (magenta(RenderedFrame.argb(image, w, h, sampleX, y))) {
						if (hits++ == 0) {
							firstRow = y;
						}
						lastRow = y;
					}
				}
			}
			Map<String, Object> diagnostics = new HashMap<>(Map.of("guiSize", List.of(w, h), "targetSize", List.of(image.getWidth(), image.getHeight()),
					"sampleXUpperYLowerY", List.of(x, upperY, lowerY), "sampleArgb", List.of(argbHex(upper), argbHex(lower)), "neighborhood",
					List.of(left, top, right, bottom), "magentaPixels", hits, "magentaFirstLastY", List.of(firstRow, lastRow), "centerColumnArgbEvery4Rows",
					centerColumn));
			if (failureImage != null && !new Samples(tagged, !tagged).equals(new Samples(magenta(upper), magenta(lower)))) {
				try {
					Files.createDirectories(failureImage.getParent());
					image.writeToFile(failureImage);
					diagnostics.put("screenshot", failureImage.toAbsolutePath().toString());
				} catch (IOException e) {
					diagnostics.put("screenshotError", e.toString());
				}
			}
			return new PixelReadback(upper, lower, diagnostics);
		});
	}

	private static String argbHex(int argb) {
		return "%08x".formatted(argb);
	}

	private static boolean magenta(int rgb) {
		int red = (rgb >> 16) & 255;
		int green = (rgb >> 8) & 255;
		int blue = rgb & 255;
		return red > green + 25 && blue > green + 20;
	}
}
