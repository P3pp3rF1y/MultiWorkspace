package net.p3pp3rf1y.devclientautomation.regression.actions;

import com.google.gson.JsonObject;
import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.p3pp3rf1y.devclientautomation.input.VirtualInput;
import net.p3pp3rf1y.devclientautomation.input.VirtualInputState;
import net.p3pp3rf1y.sophisticatedbackpacks.client.gui.BackpackScreen;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;

public final class AssertBackpackSlotReflowAction extends TypedRegressionAction<Boolean> {
	public AssertBackpackSlotReflowAction() {
		super("assert.backpackSlotReflow", "1", Set.of(CLIENT_CAPABILITY, "sophisticatedbackpacks"));
	}

	@Override
	protected Boolean parseArguments(JsonObject args, String description) {
		requireOnly(args, Set.of("operation"), description);
		return switch (requireString(args, "operation", description)) {
			case "numberKey" -> false;
			case "resizeQuickCraft" -> true;
			default -> throw new IllegalArgumentException("Invalid backpack reflow operation on " + description);
		};
	}

	private record Center(int x, int y) {
	}

	@Override
	protected RegressionActionExecution start(RegressionExecutionContext context, Boolean resize) {
		return new TickRegressionActionExecution(context) {
			private BackpackScreen screen;
			private AbstractContainerMenu menu;
			private List<ItemStack> expected;
			private ItemStack expectedCarried;
			private MenuSnapshot pickup;
			private int originalWidth;
			private int originalHeight;
			private Slot clippedSlot;
			private CompletableFuture<Boolean> beforeServer;
			private CompletableFuture<String> pickupServer;
			private CompletableFuture<Boolean> afterServer;
			private Center before;
			private Center after;
			private Center decoyBefore;
			private int phase;
			private boolean held;
			private boolean resized;

			@Override
			public RegressionActionProgress tick() {
				if (!(context.minecraft().gui.screen() instanceof BackpackScreen active)) {
					if (pickup != null && phase == 0) {
						Screen actual = context.minecraft().gui.screen();
						observe(screen.getClass().getName(), actual == null ? "no screen" : actual.getClass().getName());
					}
					return fail("A real backpack screen is not active");
				}
				if (screen == null) {
					screen = active;
					menu = active.getMenu();
					context.registerClientRestoration("backpack-slot-reflow", this::restore);
				}
				if (screen != active || menu != context.minecraft().player.containerMenu || screen.getMenu() != menu) {
					if (pickup != null && phase == 0) {
						String difference = pickup.difference(context.minecraft().player.containerMenu);
						observe("original active client screen and menu",
								difference.isEmpty() ? "object identity changed with matching menu fields" : difference);
					}
					return fail("Backpack menu identity changed during slot reflow");
				}
				if (expected == null) {
					expected = new ArrayList<>(menu.slots.stream().map(slot -> slot.getItem().copy()).toList());
					expectedCarried = menu.getCarried().copy();
					if (resize) {
						pickup = new MenuSnapshot(menu.getClass(), menu.containerId, List.copyOf(expected), expectedCarried);
						return RegressionActionProgress.WAITING;
					}
					int containerId = menu.containerId;
					beforeServer = context.onServerResult(player -> player.containerMenu.containerId == containerId && matches(player.containerMenu));
					return RegressionActionProgress.WAITING;
				}
				if (phase == 0 && resize) {
					String clientDifference = pickup.difference(menu);
					if (!clientDifference.isEmpty()) {
						observe("original post-pickup snapshot", Map.of("client", clientDifference));
						return failAssertion("Client changed from the original post-pickup snapshot before quick-craft");
					}
					if (pickupServer == null) {
						MenuSnapshot snapshot = pickup;
						pickupServer = context.onServerResult(player -> snapshot.difference(player.containerMenu));
					}
					RegressionActionProgress status = await(pickupServer);
					if (status != RegressionActionProgress.PASSED) {
						return status;
					}
					String serverDifference = pickupServer.join();
					observe("original post-pickup snapshot on both sides",
							Map.of("client", "matched", "server", serverDifference.isEmpty() ? "matched" : serverDifference));
					if (!serverDifference.isEmpty()) {
						pickupServer = null;
						return RegressionActionProgress.WAITING;
					}
				} else if (phase == 0) {
					RegressionActionProgress status = await(beforeServer);
					if (status != RegressionActionProgress.PASSED) {
						return status;
					}
					if (!beforeServer.join()) {
						return fail("Server backpack menu or the starting slot contents did not match the client");
					}
				}
				if (phase < 3) {
					return resize ? resizeAndDrag() : searchAndSwap();
				}
				return awaitFinalContents();
			}

			private RegressionActionProgress searchAndSwap() {
				Slot target = menu.getSlot(5);
				Slot decoy = menu.getSlot(0);
				int hotbar = screen.getMenu().getNumberOfStorageInventorySlots() + 27 + 7;
				if (phase == 0) {
					if (!target.hasItem() || !menu.getSlot(hotbar).hasItem() || !menu.getCarried().isEmpty()) {
						return fail("Backpack number-key fixture is missing its two stacks or has a nonempty cursor");
					}
					before = center(target);
					decoyBefore = center(decoy);
					if (screen.getHoveredSlot(decoyBefore.x(), decoyBefore.y()) != decoy) {
						return fail("The search decoy was not initially selectable");
					}
					screen.setExternalSearchPhrase("diamond");
					phase = 1;
					return RegressionActionProgress.WAITING;
				}
				after = center(target);
				Center decoyAfter = center(decoy);
				if (before.equals(after) || screen.getHoveredSlot(decoyBefore.x(), decoyBefore.y()) == decoy
						|| screen.getHoveredSlot(decoyAfter.x(), decoyAfter.y()) == decoy) {
					return fail("Core search did not reflow the target and hide the decoy");
				}
				VirtualInput.movePointer(after.x(), after.y());
				if (screen.getRawHoveredSlot() != target) {
					return fail("Production hover did not resolve the reflowed target");
				}
				if (!VirtualInput.pressScreenKey(screen, context.minecraft().options.keyHotbarSlots[7])) {
					return fail("The configured number key was not handled");
				}
				ItemStack stored = expected.set(target.index, expected.get(hotbar));
				expected.set(hotbar, stored);
				phase = 3;
				return RegressionActionProgress.WAITING;
			}

			private RegressionActionProgress resizeAndDrag() {
				Slot first = menu.getSlot(0);
				Slot second = menu.getSlot(1);
				if (phase == 0) {
					if (expectedCarried.getCount() != 9 || first.hasItem() || second.hasItem()) {
						return fail("Quick-craft fixture requires nine carried items and two empty target slots");
					}
					originalWidth = screen.width;
					originalHeight = screen.height;
					resized = true;
					screen.resize(originalWidth, 204);
					phase = 1;
					return RegressionActionProgress.WAITING;
				}
				if (phase == 1) {
					clippedSlot = menu.getSlot(3 * screen.getSlotsOnLine());
					Center clipped = center(clippedSlot);
					if (screen.getHoveredSlot(clipped.x(), clipped.y()) != clippedSlot) {
						return fail("The pre-resize layout did not expose its fourth storage row");
					}
					Center source = center(first);
					before = center(second);
					VirtualInput.movePointer(source.x(), source.y());
					if (screen.getRawHoveredSlot() != first) {
						return fail("Production hover did not resolve the first quick-craft slot");
					}
					VirtualInputState.withModifiers(0, () -> {
						held = true;
						VirtualInput.pressMouseButton(InputConstants.MOUSE_BUTTON_LEFT);
						return null;
					});
					if (!VirtualInput.dragPointer(screen, source.x(), source.y(), InputConstants.MOUSE_BUTTON_LEFT, 1, 0)
							|| !ItemStack.matches(menu.getCarried(), expectedCarried)) {
						return fail("First quick-craft selection did not preserve the held stack");
					}
					screen.resize(originalWidth, 156);
					phase = 2;
					return RegressionActionProgress.WAITING;
				}
				after = center(second);
				Center clipped = center(clippedSlot);
				if (screen.getHoveredSlot(clipped.x(), clipped.y()) == clippedSlot || before.equals(after)) {
					return fail("Live resize did not cross a storage row threshold and move the target");
				}
				if (!VirtualInput.dragPointer(screen, after.x(), after.y(), InputConstants.MOUSE_BUTTON_LEFT, after.x() - before.x(), after.y() - before.y())
						|| screen.getRawHoveredSlot() != second) {
					return fail("The held drag did not reach the second quick-craft slot after resize");
				}
				VirtualInput.releaseMouseButton();
				held = false;
				expected.set(first.index, expectedCarried.copyWithCount(4));
				expected.set(second.index, expectedCarried.copyWithCount(4));
				expectedCarried = expectedCarried.copyWithCount(1);
				phase = 3;
				return RegressionActionProgress.WAITING;
			}

			private RegressionActionProgress awaitFinalContents() {
				if (!matches(menu)) {
					return RegressionActionProgress.WAITING;
				}
				if (afterServer == null) {
					int containerId = menu.containerId;
					afterServer = context.onServerResult(player -> player.containerMenu.containerId == containerId && matches(player.containerMenu));
					return RegressionActionProgress.WAITING;
				}
				RegressionActionProgress result = await(afterServer);
				if (result != RegressionActionProgress.PASSED) {
					return result;
				}
				if (!afterServer.join()) {
					afterServer = null;
					return RegressionActionProgress.WAITING;
				}
				observe(Map.of("menuId", menu.containerId, "oldCenter", before.toString()),
						Map.of("newCenter", after.toString(), "carried", expectedCarried.toString()));
				restore();
				return RegressionActionProgress.PASSED;
			}

			private boolean matches(AbstractContainerMenu actual) {
				if (actual.slots.size() != expected.size() || !ItemStack.matches(actual.getCarried(), expectedCarried)) {
					return false;
				}
				for (int index = 0; index < expected.size(); index++) {
					if (!ItemStack.matches(actual.getSlot(index).getItem(), expected.get(index))) {
						return false;
					}
				}
				return true;
			}

			private Center center(Slot slot) {
				return new Center(screen.getLeftPos() + slot.x + 8, screen.getTopPos() + slot.y + 8);
			}

			private void restore() {
				if (held) {
					VirtualInput.releaseMouseButton();
					held = false;
				}
				if (context.minecraft().gui.screen() == screen) {
					if (resized) {
						screen.resize(originalWidth, originalHeight);
					} else if (!resize) {
						screen.setExternalSearchPhrase("");
					}
				}
				resized = false;
			}
		};
	}

	private record MenuSnapshot(Class<?> type, int id, List<ItemStack> slots, ItemStack carried) {
		private String difference(AbstractContainerMenu actual) {
			if (actual.getClass() != type) {
				return difference("type", type.getName(), actual.getClass().getName());
			}
			if (actual.containerId != id) {
				return difference("id", id, actual.containerId);
			}
			if (actual.slots.size() != slots.size()) {
				return difference("slot count", slots.size(), actual.slots.size());
			}
			if (!ItemStack.matches(carried, actual.getCarried())) {
				return stackDifference("cursor", carried, actual.getCarried());
			}
			for (int index = 0; index < slots.size(); index++) {
				ItemStack stack = actual.getSlot(index).getItem();
				if (!ItemStack.matches(slots.get(index), stack)) {
					return stackDifference("slot " + index, slots.get(index), stack);
				}
			}
			return "";
		}

		private static String stackDifference(String position, ItemStack expected, ItemStack actual) {
			return difference(position, describe(expected), describe(actual));
		}

		private static String describe(ItemStack stack) {
			return stack + " count=" + stack.getCount() + " components=" + stack.getComponentsPatch();
		}

		private static String difference(String field, Object expected, Object actual) {
			return field + ": expected " + expected + ", got " + actual;
		}
	}
}
