package net.p3pp3rf1y.devclientautomation.regression.actions;

import com.google.gson.JsonObject;
import net.p3pp3rf1y.sophisticatedcore.client.gui.StorageScreenBase;

import java.util.Map;
import java.util.Set;

public final class AssertCraftingTweakButtonsAction extends TypedRegressionAction<Integer> {
	public AssertCraftingTweakButtonsAction() {
		super("assert.craftingTweakButtons", "1", Set.of("minecraft:client", "sophisticatedcore", "craftingtweaks"));
	}

	@Override
	protected Integer parseArguments(JsonObject args, String description) {
		requireOnly(args, Set.of("count"), description);
		return requireNonNegativeInt(args, "count", description);
	}

	@Override
	protected RegressionActionExecution start(RegressionExecutionContext context, Integer expectedCount) {
		return new TickRegressionActionExecution(context) {
			@Override
			public RegressionActionProgress tick() {
				if (!(context.minecraft().gui.screen() instanceof StorageScreenBase<?> screen)) {
					return fail("Storage screen is not active for Crafting Tweaks button assertion");
				}
				int count = CraftingTweakButtons.on(screen).size();
				observe(Map.of("count", expectedCount), Map.of("count", count));
				return count == expectedCount
						? RegressionActionProgress.PASSED
						: failAssertion("Expected " + expectedCount + " Crafting Tweaks buttons but found " + count);
			}
		};
	}
}
