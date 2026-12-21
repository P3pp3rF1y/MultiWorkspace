package net.p3pp3rf1y.devclientautomation.regression.actions;

import com.google.gson.JsonObject;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.inventory.CraftingScreen;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.CraftingMenu;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.p3pp3rf1y.devclientautomation.input.VirtualInput;

import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;

/** Production key request, server target discovery and fenced observation of the HUD texture. */
public final class AssertItemActionsHighlightAction extends TypedRegressionAction<Boolean> {
	private static final int LINE_WIDTH = 182;
	private static final int LINE_HEIGHT = 5;

	public AssertItemActionsHighlightAction() {
		super("assert.itemActionsHighlight", "1", Set.of(CLIENT_CAPABILITY, "sophisticateditemactions"));
	}

	@Override
	protected Boolean parseArguments(JsonObject args, String description) {
		requireOnly(args, Set.of(), description);
		return true;
	}

	@Override
	protected RegressionActionExecution start(RegressionExecutionContext context, Boolean ignored) {
		return new TickRegressionActionExecution(context) {
			private CompletableFuture<Void> fixture;
			private CompletableFuture<Integer> serverMenu;
			private CompletableFuture<int[]> frame;
			private CompletableFuture<Boolean> transferState;
			private CraftingScreen screen;
			private KeyMapping key;
			private BlockPos destination;
			private int[] baseline;
			private int width;
			private int height;
			private int dot;
			private int phase;
			private int due;

			@Override
			public RegressionActionProgress tick() {
				int now = context.coordinatorTicks();
				if (fixture == null) {
					destination = context.standingPosition().offset(3, 0, 3);
					fixture = context.onServer(player -> {
						ServerLevel level = player.level();
						context.journal().recordBlock(level, destination);
						context.journal().recordBlock(level, context.target());
						level.setBlockAndUpdate(destination, Blocks.CHEST.defaultBlockState());
						level.setBlockAndUpdate(context.target(), Blocks.CRAFTING_TABLE.defaultBlockState());
						if (!(level.getBlockEntity(destination) instanceof ChestBlockEntity chest)) {
							throw RegressionActionFailure.infrastructure("Item Actions target chest lacks a block entity");
						}
						chest.setItem(0, new ItemStack(Items.DIAMOND, 64));
						player.getInventory().setItem(0, new ItemStack(Items.COBBLESTONE, 2));
						player.getInventory().setItem(9, new ItemStack(Items.EMERALD, 3));
						player.getInventory().setItem(10, new ItemStack(Items.DIAMOND, 3));
						player.getInventory().setItem(11, ItemStack.EMPTY);
						player.getInventory().setItem(12, new ItemStack(Items.DIAMOND));
						player.getInventory().setChanged();
						player.inventoryMenu.broadcastFullState();
					});
					due = now + 8;
					return RegressionActionProgress.WAITING;
				}
				RegressionActionProgress prepared = await(fixture);
				if (prepared != RegressionActionProgress.PASSED || now < due) {
					return prepared == RegressionActionProgress.PASSED ? RegressionActionProgress.WAITING : prepared;
				}
				if (phase == 0) {
					return captureBaseline();
				}
				if (phase == 1) {
					RegressionActionProgress opened = await(serverMenu);
					if (opened != RegressionActionProgress.PASSED) {
						return opened;
					}
					if (!(context.minecraft().gui.screen() instanceof CraftingScreen crafting) || crafting.getMenu().containerId != serverMenu.join()) {
						return RegressionActionProgress.WAITING;
					}
					screen = crafting;
					key = itemActionKey("ITEM_HIGHLIGHT_KEYBIND");
					if (!context.minecraft().player.getMainHandItem().is(Items.COBBLESTONE) || !pointAtPlayerSlot(11, ItemStack.EMPTY)) {
						return fail("Could not establish the blank-hover and held-item decoy fixture");
					}
					VirtualInput.pressScreenKey(screen, key);
					VirtualInput.pressKeyboardKey(itemActionKey("ITEM_DEPOSIT_KEYBIND"));
					VirtualInput.pressKeyboardKey(itemActionKey("ITEM_RESTOCK_KEYBIND"));
					phase = 2;
					due = now + 12;
					return RegressionActionProgress.WAITING;
				}
				if (phase >= 2 && phase <= 5) {
					if (context.minecraft().gui.screen() != screen || context.minecraft().player.containerMenu != screen.getMenu()) {
						return fail("Blank or nonmatching hover unexpectedly closed/replaced the menu");
					}
					if (phase == 2) {
						RegressionActionProgress blank = requireTransferState(3, 1, 64);
						if (blank != RegressionActionProgress.PASSED) {
							return blank;
						}
						if (!pointAtPlayerSlot(9, new ItemStack(Items.EMERALD, 3))) {
							return fail("Production hover did not pick the unmatched adjacent stack");
						}
						VirtualInput.pressScreenKey(screen, key);
						due = now + 12;
						phase = 3;
						return RegressionActionProgress.WAITING;
					}
					if (phase == 3) {
						if (!pointAtPlayerSlot(10, new ItemStack(Items.DIAMOND, 3))) {
							return fail("Production hover did not pick the stack to restock");
						}
						VirtualInput.pressKeyboardKey(itemActionKey("ITEM_RESTOCK_KEYBIND"));
						due = now + 12;
						phase = 4;
						return RegressionActionProgress.WAITING;
					}
					if (phase == 4) {
						RegressionActionProgress restocked = requireTransferState(64, 1, 3);
						if (restocked != RegressionActionProgress.PASSED) {
							return restocked;
						}
						if (!pointAtPlayerSlot(12, new ItemStack(Items.DIAMOND))) {
							return fail("Production hover did not pick the stack to deposit");
						}
						VirtualInput.pressKeyboardKey(itemActionKey("ITEM_DEPOSIT_KEYBIND"));
						due = now + 12;
						phase = 5;
						return RegressionActionProgress.WAITING;
					}
					RegressionActionProgress deposited = requireTransferState(64, 0, 4);
					if (deposited != RegressionActionProgress.PASSED) {
						return deposited;
					}
					if (!pointAtPlayerSlot(10, new ItemStack(Items.DIAMOND, 64)) || !VirtualInput.pressScreenKey(screen, key)) {
						return fail("Production hover/key path did not consume the matching stack");
					}
					if (context.minecraft().gui.screen() != screen) {
						return fail("Highlight closed the menu locally rather than awaiting the server result");
					}
					phase = 6;
					due = now + 4;
					return RegressionActionProgress.WAITING;
				}
				if (context.minecraft().gui.screen() == screen) {
					return RegressionActionProgress.WAITING;
				}
				if (context.minecraft().gui.screen() != null) {
					return fail("Highlight replaced the menu rather than closing it");
				}
				return assertHud();
			}

			private RegressionActionProgress requireTransferState(int restockCount, int depositCount, int targetCount) {
				ItemStack expectedRestock = new ItemStack(Items.DIAMOND, restockCount);
				ItemStack expectedDeposit = depositCount == 0 ? ItemStack.EMPTY : new ItemStack(Items.DIAMOND, depositCount);
				if (transferState == null) {
					int containerId = screen.getMenu().containerId;
					transferState = context.onServerResult(player -> player.containerMenu.containerId == containerId
							&& player.level().getBlockEntity(destination) instanceof ChestBlockEntity chest
							&& ItemStack.matches(chest.getItem(0), new ItemStack(Items.DIAMOND, targetCount))
							&& ItemStack.matches(player.getInventory().getItem(10), expectedRestock)
							&& ItemStack.matches(player.getInventory().getItem(12), expectedDeposit)
							&& ItemStack.matches(player.getInventory().getItem(0), new ItemStack(Items.COBBLESTONE, 2))
							&& ItemStack.matches(player.getInventory().getItem(9), new ItemStack(Items.EMERALD, 3))
							&& player.getInventory().getItem(11).isEmpty());
					return RegressionActionProgress.WAITING;
				}
				RegressionActionProgress status = await(transferState);
				if (status != RegressionActionProgress.PASSED) {
					return status;
				}
				boolean matched = transferState.join();
				transferState = null;
				Inventory inventory = context.minecraft().player.getInventory();
				if (!matched || !ItemStack.matches(inventory.getItem(10), expectedRestock) || !ItemStack.matches(inventory.getItem(12), expectedDeposit)
						|| !ItemStack.matches(inventory.getItem(0), new ItemStack(Items.COBBLESTONE, 2))
						|| !ItemStack.matches(inventory.getItem(9), new ItemStack(Items.EMERALD, 3)) || !inventory.getItem(11).isEmpty()) {
					return fail("Item Actions transfer counts differ on the client or server (player restock/deposit and target " + restockCount + "/"
							+ depositCount + "/" + targetCount + ")");
				}
				return RegressionActionProgress.PASSED;
			}

			private RegressionActionProgress captureBaseline() {
				Minecraft minecraft = context.minecraft();
				if (minecraft.gui.screen() != null) {
					return fail("Highlight baseline requires the unobstructed world HUD");
				}
				if (frame == null) {
					width = minecraft.getWindow().getGuiScaledWidth();
					height = minecraft.getWindow().getGuiScaledHeight();
					double dx = destination.getX() + 0.5 - minecraft.player.getX();
					double dz = destination.getZ() + 0.5 - minecraft.player.getZ();
					float yaw = Mth.wrapDegrees((float) Math.toDegrees(Math.atan2(dz, dx)) - 90F - minecraft.player.getYRot());
					if (Math.abs(yaw) <= 25 || dx * dx + dz * dz >= 32 * 32 || width < LINE_WIDTH || height < 80) {
						return fail("Highlight fixture is not off-axis/in range, or the HUD is too small");
					}
					dot = Math.round((Math.clamp(yaw / 55F, -1F, 1F) + 1F) * 177 / 2F);
					frame = sampleHud();
					return RegressionActionProgress.WAITING;
				}
				RegressionActionProgress status = await(frame);
				if (status != RegressionActionProgress.PASSED) {
					return status;
				}
				baseline = frame.join();
				frame = null;
				serverMenu = context.onServerResult(player -> {
					ServerLevel level = player.level();
					player.openMenu(level.getBlockState(context.target()).getMenuProvider(level, context.target()));
					if (!(player.containerMenu instanceof CraftingMenu)) {
						throw RegressionActionFailure.infrastructure("Real crafting table did not open its menu");
					}
					return player.containerMenu.containerId;
				});
				phase = 1;
				return RegressionActionProgress.WAITING;
			}

			private boolean pointAtPlayerSlot(int inventorySlot, ItemStack expected) {
				for (Slot slot : screen.getMenu().slots) {
					if (slot.container == context.minecraft().player.getInventory() && slot.getContainerSlot() == inventorySlot
							&& ItemStack.matches(slot.getItem(), expected)) {
						VirtualInput.movePointer(screen.getLeftPos() + slot.x + 8, screen.getTopPos() + slot.y + 8);
						return screen.getRawHoveredSlot() == slot;
					}
				}
				return false;
			}

			private RegressionActionProgress assertHud() {
				if (context.minecraft().getWindow().getGuiScaledWidth() != width || context.minecraft().getWindow().getGuiScaledHeight() != height) {
					return fail("HUD geometry changed after the baseline");
				}
				if (frame == null) {
					frame = sampleHud();
					return RegressionActionProgress.WAITING;
				}
				RegressionActionProgress status = await(frame);
				if (status != RegressionActionProgress.PASSED) {
					return status;
				}
				int[] pixels = frame.join();
				int guideChanges = 0;
				int greenDotChanges = 0;
				for (int x = 0; x < LINE_WIDTH; x++) {
					for (int y = 0; y < LINE_HEIGHT; y++) {
						int index = x + y * LINE_WIDTH;
						int pixel = pixels[index];
						if (pixel == baseline[index]) {
							continue;
						}
						if (x >= dot && x < dot + 5) {
							int red = pixel >> 16;
							int green = pixel >> 8 & 255;
							int blue = pixel & 255;
							if (green - red >= 30 && green - blue >= 30) {
								greenDotChanges++;
							}
						} else if (y == 2) {
							guideChanges++;
						}
					}
				}
				if (guideChanges >= 100 && greenDotChanges >= 3) {
					observe(Map.of("menuId", screen.getMenu().containerId, "target", destination.toShortString()),
							Map.of("guidePixelChanges", guideChanges, "matchingDotPixelChanges", greenDotChanges, "dotX", dot));
					return RegressionActionProgress.PASSED;
				}
				frame = null;
				return RegressionActionProgress.WAITING;
			}

			private CompletableFuture<int[]> sampleHud() {
				return RenderedFrame.read(context.minecraft(), image -> {
					int[] result = new int[LINE_WIDTH * LINE_HEIGHT];
					for (int y = 0; y < LINE_HEIGHT; y++) {
						for (int x = 0; x < LINE_WIDTH; x++) {
							result[x + y * LINE_WIDTH] = RenderedFrame.rgb(image, width, height, (width - LINE_WIDTH) / 2 + x, height - 80 + y);
						}
					}
					return result;
				});
			}
		};
	}

	private static KeyMapping itemActionKey(String field) {
		try {
			Class<?> handler = Class.forName("net.p3pp3rf1y.sophisticateditemactions.client.ClientEventHandler");
			return (KeyMapping) handler.getField(field).get(null);
		} catch (ReflectiveOperationException e) {
			throw new IllegalStateException("Item Actions key mapping is not available: " + field, e);
		}
	}
}
