package net.p3pp3rf1y.devclientautomation.regression.actions;

import com.google.gson.JsonObject;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;

import java.util.Set;

public final class ReinitializeScreenAction extends TypedRegressionAction<ReinitializeScreenAction.Arguments> {
	public record Arguments() {
	}

	public ReinitializeScreenAction() {
		super("screen.reinitialize", "1", Set.of("minecraft:client"));
	}

	@Override
	protected Arguments parseArguments(JsonObject args, String description) {
		requireNoArguments(args, description);
		return new Arguments();
	}

	@Override
	protected RegressionActionExecution start(RegressionExecutionContext context, Arguments arguments) {
		return new TickRegressionActionExecution(context) {
			@Override
			public RegressionActionProgress tick() {
				Minecraft minecraft = context.minecraft();
				Screen screen = minecraft.gui.screen();
				if (screen == null) {
					return fail("No active screen to reinitialize");
				}
				// Exercise the normal resize/rebuild path without touching the actual window.
				screen.resize(screen.width, screen.height);
				return minecraft.gui.screen() == screen ? RegressionActionProgress.PASSED : fail("Active screen changed during reinitialization");
			}
		};
	}
}
