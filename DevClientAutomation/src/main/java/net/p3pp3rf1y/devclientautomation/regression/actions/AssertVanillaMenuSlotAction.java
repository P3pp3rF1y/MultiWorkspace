package net.p3pp3rf1y.devclientautomation.regression.actions;

import com.google.gson.JsonObject;
import net.minecraft.client.gui.screens.inventory.CraftingScreen;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.inventory.CraftingMenu;
import net.minecraft.world.item.ItemStack;

import java.util.Set;
import java.util.concurrent.CompletableFuture;

/** Observes the target crafting slot on both sides before a conformance drag is recovered. */
public final class AssertVanillaMenuSlotAction extends TypedRegressionAction<AssertVanillaMenuSlotAction.Arguments> {
	public record Arguments(int slot, String item, int count) {
	}

	public AssertVanillaMenuSlotAction() {
		super("assert.vanillaMenuSlot", "1", Set.of("minecraft:client"));
	}

	@Override
	protected Arguments parseArguments(JsonObject args, String description) {
		requireOnly(args, Set.of("slot", "item", "count"), description);
		return new Arguments(requireNonNegativeInt(args, "slot", description), requireString(args, "item", description),
				requireNonNegativeInt(args, "count", description));
	}

	@Override
	protected RegressionActionExecution start(RegressionExecutionContext context, Arguments arguments) {
		return new TickRegressionActionExecution(context) {
			private CompletableFuture<String> server;
			private int deadline = -1;

			@Override
			public RegressionActionProgress tick() {
				if (!(context.minecraft().screen instanceof CraftingScreen screen) || arguments.slot() >= screen.getMenu().slots.size()) {
					return fail("A real crafting screen with target slot is not active");
				}
				if (deadline < 0) {
					deadline = context.minecraft().player.tickCount + 40;
				}
				if (server == null) {
					int id = screen.getMenu().containerId;
					server = context.onServerResult(player -> {
						if (!(player.containerMenu instanceof CraftingMenu menu) || menu.containerId != id || arguments.slot() >= menu.slots.size()) {
							return "different server crafting menu";
						}
						return describe(menu.getSlot(arguments.slot()).getItem());
					});
					return RegressionActionProgress.WAITING;
				}
				if (!server.isDone()) {
					return RegressionActionProgress.WAITING;
				}
				String expected = arguments.item() + " x " + arguments.count();
				String client = describe(screen.getMenu().getSlot(arguments.slot()).getItem());
				String actualServer = server.join();
				if (client.equals(expected) && actualServer.equals(expected)) {
					return RegressionActionProgress.PASSED;
				}
				if (context.minecraft().player.tickCount >= deadline) {
					return failAssertion(
							"Crafting target slot " + arguments.slot() + " expected " + expected + ", client=" + client + ", server=" + actualServer);
				}
				server = null;
				return RegressionActionProgress.WAITING;
			}
		};
	}

	private static String describe(ItemStack stack) {
		return BuiltInRegistries.ITEM.getKey(stack.getItem()) + " x " + stack.getCount();
	}
}
