package net.p3pp3rf1y.devclientautomation.regression.actions;

import com.google.gson.JsonObject;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;

import java.util.Set;
import java.util.concurrent.CompletableFuture;

/** Selects a hotbar slot through its configured key binding and awaits client/server agreement. */
public final class SelectHotbarSlotAction extends TypedRegressionAction<SelectHotbarSlotAction.Arguments> {
	public record Arguments(int slot) {
	}

	public SelectHotbarSlotAction() {
		super("player.selectHotbarSlot", "1", Set.of("minecraft:client"));
	}

	@Override
	protected Arguments parseArguments(JsonObject args, String description) {
		requireOnly(args, Set.of("slot"), description);
		int slot = requireNonNegativeInt(args, "slot", description);
		if (slot > 8) {
			throw new IllegalArgumentException("Argument slot on " + description + " must be between 0 and 8");
		}
		return new Arguments(slot);
	}

	@Override
	protected RegressionActionExecution start(RegressionExecutionContext context, Arguments arguments) {
		return new TickRegressionActionExecution(context) {
			private int deadline = -1;
			private boolean dispatched;
			private int serverSlot = -1;
			private CompletableFuture<Integer> server;

			@Override
			public RegressionActionProgress tick() {
				Minecraft minecraft = context.minecraft();
				if (deadline < 0) {
					deadline = minecraft.player.tickCount + 100;
				}
				if (!dispatched) {
					if (minecraft.screen != null) {
						return fail("Hotbar key selection requires a closed screen");
					}
					KeyMapping.click(minecraft.options.keyHotbarSlots[arguments.slot()].getKey());
					dispatched = true;
				}
				if (minecraft.player.getInventory().selected == arguments.slot()) {
					if (server == null) {
						server = context.onServerResult(player -> player.getInventory().selected);
						return RegressionActionProgress.WAITING;
					}
					if (server.isDone()) {
						serverSlot = server.join();
						if (serverSlot == arguments.slot()) {
							return RegressionActionProgress.PASSED;
						}
						server = null;
					}
				}
				if (minecraft.player.tickCount >= deadline) {
					context.putDiagnostic("selectedHotbarSlot.client", minecraft.player.getInventory().selected);
					context.putDiagnostic("selectedHotbarSlot.server", serverSlot);
					return fail("Hotbar slot did not synchronize to " + arguments.slot() + " within 100 ticks");
				}
				return RegressionActionProgress.WAITING;
			}
		};
	}
}
