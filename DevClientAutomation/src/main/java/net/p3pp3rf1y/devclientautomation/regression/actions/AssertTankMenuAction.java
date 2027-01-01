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

	public record Arguments(String area, int slot, String item, int count, String cursor, int cursorCount, String fluid) {
	}

	public AssertTankMenuAction() {
		super("assert.tankMenu", "2", Set.of(CLIENT_CAPABILITY, "sophisticatedstorage"));
	}

	@Override
	protected Arguments parseArguments(JsonObject args, String description) {
		requireOnly(args, Set.of("area", "slot", "item", "count", "cursor", "cursorCount", "fluid"), description);
		String area = optionalString(args, "area", "extra", description);
		if (!Set.of("extra", "upgrade").contains(area))
			throw new IllegalArgumentException("Invalid tank slot area on " + description);
		int slot = requireNonNegativeInt(args, "slot", description);
		if (area.equals("extra") && slot > 3)
			throw new IllegalArgumentException("Tank container slot must be 0..3 on " + description);
		return new Arguments(area, slot, requireString(args, "item", description), optionalNonNegativeInt(args, "count", 1, description),
				optionalString(args, "cursor", "minecraft:air", description), optionalNonNegativeInt(args, "cursorCount", 0, description),
				optionalString(args, "fluid", "", description));
	}

	@Override
	protected RegressionActionExecution start(RegressionExecutionContext context, Arguments args) {
		return new TickRegressionActionExecution(context) {
			private final Map<String, String> expected = Map.of("slot", describe(args.item(), args.count()), "cursor",
					describe(args.cursor(), args.cursorCount()), "fluid", args.fluid());
			private CompletableFuture<Map<String, String>> server;
			private int deadline = -1;

			@Override
			public RegressionActionProgress tick() {
				if (deadline < 0)
					deadline = context.coordinatorTicks() + 120;
				if (server == null)
					server = context.onServerResult(player -> sample(player.containerMenu, args));
				if (!server.isDone())
					return RegressionActionProgress.WAITING;
				try {
					Map<String, String> client = context.minecraft().screen instanceof TankScreen<?> screen
							&& screen.getMenu() == context.minecraft().player.containerMenu ? sample(screen.getMenu(), args) : Map.of("menu", "missing screen");
					observe(Map.of("server", expected, "client", expected), Map.of("server", server.join(), "client", client));
					if (expected.equals(server.join()) && expected.equals(client))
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

	private static Map<String, String> sample(AbstractContainerMenu container, Arguments args) {
		if (!(container instanceof ITankMenu tank) || !(container instanceof StorageContainerMenuBase<?> menu))
			return Map.of("menu", "missing tank");
		boolean upgrade = args.area().equals("upgrade");
		int size = upgrade ? menu.getStorageWrapper().getUpgradeHandler().getSlots() : menu.getExtraSlots().size();
		String slot = "missing " + args.area() + " slot " + args.slot();
		if (args.slot() < size) {
			slot = describe(upgrade ? menu.getSlot(menu.getInventorySlotsSize() + args.slot()).getItem() : menu.getExtraSlots().get(args.slot()).getItem());
		}
		return Map.of("slot", slot, "cursor", describe(menu.getCarried()), "fluid",
				args.fluid().isEmpty() ? "" : BuiltInRegistries.FLUID.getKey(tank.getFluid().getFluid()).toString());
	}

	private static String describe(ItemStack stack) {
		return describe(BuiltInRegistries.ITEM.getKey(stack.getItem()).toString(), stack.getCount());
	}

	private static String describe(String item, int count) {
		return count + " " + item;
	}
}
