package net.p3pp3rf1y.devclientautomation.regression.actions;

import com.google.gson.JsonObject;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.storage.LevelResource;
import net.p3pp3rf1y.devclientautomation.regression.DisposableRuntime;

import java.util.Set;
import java.util.concurrent.CompletableFuture;

public final class ReopenWorldAction extends TypedRegressionAction<Boolean> {
	public ReopenWorldAction() {
		super("world.reopen", "1", Set.of(CLIENT_CAPABILITY));
	}

	@Override
	protected Boolean parseArguments(JsonObject args, String description) {
		requireNoArguments(args, description);
		return true;
	}

	@Override
	protected RegressionActionExecution start(RegressionExecutionContext context, Boolean unused) {
		return new TickRegressionActionExecution(context) {
			private CompletableFuture<String> world;
			private MinecraftServer original;
			private boolean reopening;
			private boolean failed;

			@Override
			public RegressionActionProgress tick() {
				if (failed)
					return fail("Automation world could not be reopened");
				if (reopening)
					return context.minecraft().getSingleplayerServer() != null && context.minecraft().getSingleplayerServer() != original
							&& context.minecraft().player != null ? RegressionActionProgress.PASSED : RegressionActionProgress.WAITING;
				if (world == null) {
					original = context.minecraft().getSingleplayerServer();
					world = context.onServerResult(player -> {
						String name = player.level().getServer().getWorldPath(LevelResource.ROOT).toAbsolutePath().normalize().getFileName().toString();
						if (!name.equals("Dev Client Automation Void Platform") && !DisposableRuntime.isConfiguredWorldName(name)) {
							throw RegressionActionFailure.infrastructure("world.reopen only operates on the dedicated automation world");
						}
						player.closeContainer();
						return name;
					});
				}
				if (!world.isDone())
					return RegressionActionProgress.WAITING;
				String name;
				try {
					name = world.join();
				} catch (RuntimeException e) {
					return fail(e.toString());
				}
				reopening = true; // disconnect pumps client ticks while waiting for the old server to finish saving.
				context.minecraft().disconnect(new TitleScreen(), false);
				context.minecraft().createWorldOpenFlows().openWorld(name, () -> failed = true);
				return RegressionActionProgress.WAITING;
			}
		};
	}
}
