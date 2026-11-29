package net.p3pp3rf1y.devclientautomation.regression.actions;

import com.google.gson.JsonObject;
import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.Util;
import net.minecraft.client.gui.screens.inventory.CraftingScreen;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.CraftingMenu;
import net.minecraft.world.inventory.Slot;
import net.p3pp3rf1y.devclientautomation.input.VirtualInput;
import net.p3pp3rf1y.devclientautomation.input.VirtualInputState;

import java.util.Set;
import java.util.concurrent.CompletableFuture;

/** Performs a bounded, production-screen click-hold-drag between crafting menu slots. */
public final class DragVanillaMenuSlotAction extends TypedRegressionAction<DragVanillaMenuSlotAction.Arguments> {
	private static final int MAX_FRAMES = 20;

	/** {@code releaseAtSource} returns to the source slot before the final release; otherwise it releases at target. */
	public record Arguments(int source, int target, int frames, boolean releaseAtSource) {
	}

	public DragVanillaMenuSlotAction() {
		super("menu.dragVanillaSlot", "1", Set.of("minecraft:client"));
	}

	@Override
	protected Arguments parseArguments(JsonObject args, String description) {
		requireOnly(args, Set.of("source", "target", "frames", "releaseAtSource"), description);
		int source = requireNonNegativeInt(args, "source", description);
		int target = requireNonNegativeInt(args, "target", description);
		int frames = optionalPositiveInt(args, "frames", 1, description);
		if (source == target || frames > MAX_FRAMES) {
			throw new IllegalArgumentException("Drag source/target must differ and frames must be between 1 and " + MAX_FRAMES + " on " + description);
		}
		return new Arguments(source, target, frames, optionalBoolean(args, "releaseAtSource", true, description));
	}

	@Override
	protected RegressionActionExecution start(RegressionExecutionContext context, Arguments arguments) {
		return new TickRegressionActionExecution(context) {
			private final long entryMillis = Util.getMillis();
			private final int entryTick = context.coordinatorTicks();
			private CompletableFuture<Void> before;
			private CompletableFuture<Void> after;
			private int containerId = -1;
			private int frame;
			private boolean pressed;
			private boolean released;

			@Override
			public RegressionActionProgress tick() {
				if (!(context.minecraft().screen instanceof CraftingScreen screen)) {
					return failAndRelease("A real crafting screen is not active");
				}
				if (arguments.source() >= screen.getMenu().slots.size() || arguments.target() >= screen.getMenu().slots.size()) {
					return failAndRelease("Vanilla menu drag slot is outside the active menu");
				}
				if (containerId < 0) {
					containerId = screen.getMenu().containerId;
				}
				if (screen.getMenu().containerId != containerId) {
					return failAndRelease("Crafting menu identity changed during drag");
				}
				if (before == null) {
					before = context.onServer(player -> requireMatchingServerMenu(player.containerMenu));
					return RegressionActionProgress.WAITING;
				}
				RegressionActionProgress beforeResult = await(before);
				if (beforeResult != RegressionActionProgress.PASSED) {
					return beforeResult;
				}
				if (!released) {
					Slot source = screen.getMenu().getSlot(arguments.source());
					Slot target = screen.getMenu().getSlot(arguments.target());
					double sourceX = screen.getGuiLeft() + source.x + 8;
					double sourceY = screen.getGuiTop() + source.y + 8;
					double targetX = screen.getGuiLeft() + target.x + 8;
					double targetY = screen.getGuiTop() + target.y + 8;
					if (!pressed) {
						// Vanilla treats another press of the same slot within 250 ms as a double-click,
						// whose PICKUP_ALL release takes precedence over the requested quick craft.
						if (Util.getMillis() - entryMillis < 250L) {
							if (context.coordinatorTicks() - entryTick >= 20) {
								return failAndRelease("Vanilla double-click interval did not elapse before drag press");
							}
							return RegressionActionProgress.WAITING;
						}
						VirtualInputState.withModifiers(0, () -> {
							VirtualInput.moveToSlot(screen, source.index);
							VirtualInput.pressMouseButton(InputConstants.MOUSE_BUTTON_LEFT);
							return null;
						});
						pressed = true;
						return RegressionActionProgress.WAITING;
					}
					if (frame < arguments.frames()) {
						double previousProgress = (double) frame / arguments.frames();
						double progress = (double) ++frame / arguments.frames();
						double x = sourceX + (targetX - sourceX) * progress;
						double y = sourceY + (targetY - sourceY) * progress;
						VirtualInputState.withModifiers(0, () -> VirtualInput.drag(screen, x, y, InputConstants.MOUSE_BUTTON_LEFT,
								x - (sourceX + (targetX - sourceX) * previousProgress), y - (sourceY + (targetY - sourceY) * previousProgress)));
						if (frame == arguments.frames() && screen.getSlotUnderMouse() != target) {
							return failAndRelease("Virtual input did not hit drag target menu slot " + arguments.target());
						}
						return RegressionActionProgress.WAITING;
					}
					if (arguments.releaseAtSource()) {
						VirtualInputState.withModifiers(0,
								() -> VirtualInput.drag(screen, sourceX, sourceY, InputConstants.MOUSE_BUTTON_LEFT, sourceX - targetX, sourceY - targetY));
					}
					VirtualInput.releaseMouseButton();
					if (context.minecraft().screen != screen || screen.getMenu().containerId != containerId) {
						return failAndRelease("Crafting menu identity changed during drag");
					}
					released = true;
					after = context.onServer(player -> requireMatchingServerMenu(player.containerMenu));
					return RegressionActionProgress.WAITING;
				}
				return await(after);
			}

			private void requireMatchingServerMenu(AbstractContainerMenu menu) {
				if (menu.containerId != containerId || !(menu instanceof CraftingMenu)) {
					throw RegressionActionFailure.infrastructure("Server menu does not match crafting menu identity");
				}
			}

			private RegressionActionProgress failAndRelease(String message) {
				if (pressed && !released) {
					VirtualInput.releaseMouseButton();
					released = true;
				}
				return fail(message);
			}
		};
	}
}
