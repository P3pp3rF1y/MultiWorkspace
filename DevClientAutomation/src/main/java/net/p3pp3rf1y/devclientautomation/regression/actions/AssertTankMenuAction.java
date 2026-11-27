package net.p3pp3rf1y.devclientautomation.regression.actions;

import com.google.gson.JsonObject;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.item.ItemStack;
import net.p3pp3rf1y.sophisticatedcore.common.gui.StorageContainerMenuBase;
import net.p3pp3rf1y.sophisticatedstorage.client.gui.TankScreen;
import net.p3pp3rf1y.sophisticatedstorage.common.gui.ITankMenu;

import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;

public final class AssertTankMenuAction extends TypedRegressionAction<AssertTankMenuAction.Arguments> {
	public record Arguments(int slot, String item, int count, String cursor, int cursorCount) {
	}

	public AssertTankMenuAction() {
		super("assert.tankMenu", "1", Set.of(CLIENT_CAPABILITY, "sophisticatedstorage"));
	}

	@Override
	protected Arguments parseArguments(JsonObject args, String description) {
		requireOnly(args, Set.of("slot", "item", "count", "cursor", "cursorCount"), description);
		int slot = requireNonNegativeInt(args, "slot", description);
		if (slot > 3)
			throw new IllegalArgumentException("Tank container slot must be 0..3 on " + description);
		return new Arguments(slot, requireString(args, "item", description), optionalNonNegativeInt(args, "count", 1, description),
				optionalString(args, "cursor", "minecraft:air", description), optionalNonNegativeInt(args, "cursorCount", 0, description));
	}

	@Override
	protected RegressionActionExecution start(RegressionExecutionContext context, Arguments args) {
		return new TickRegressionActionExecution(context) {
			private CompletableFuture<Boolean> server;
			private int deadline = -1;

			@Override
			public RegressionActionProgress tick() {
				if (deadline < 0)
					deadline = context.coordinatorTicks() + 120;
				if (server == null)
					server = context.onServerResult(player -> matches(player.containerMenu, args));
				if (!server.isDone())
					return RegressionActionProgress.WAITING;
				try {
					boolean client = context.minecraft().gui.screen() instanceof TankScreen<?> && matches(context.minecraft().player.containerMenu, args);
					observe(Map.of("server", true, "client", true), Map.of("server", server.join(), "client", client));
					if (server.join() && client)
						return RegressionActionProgress.PASSED;
				} catch (RuntimeException e) {
					return await(server.thenApply(ignored -> null));
				}
				server = null;
				return context.coordinatorTicks() >= deadline
						? failAssertion("Tank slot/cursor did not synchronize: " + expectedActual())
						: RegressionActionProgress.WAITING;
			}
		};
	}

	private static boolean matches(AbstractContainerMenu container, Arguments args) {
		if (!(container instanceof ITankMenu) || !(container instanceof StorageContainerMenuBase<?> menu) || menu.getExtraSlots().size() < 4)
			return false;
		return matchesStack(menu.getExtraSlots().get(args.slot()).getItem(), args.item(), args.count())
				&& matchesStack(menu.getCarried(), args.cursor(), args.cursorCount());
	}

	private static boolean matchesStack(ItemStack stack, String item, int count) {
		return BuiltInRegistries.ITEM.getKey(stack.getItem()).toString().equals(item) && stack.getCount() == count;
	}
}
