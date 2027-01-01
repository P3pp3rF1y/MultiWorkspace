package net.p3pp3rf1y.devclientautomation.init;

import net.p3pp3rf1y.devclientautomation.compat.create.CreateTrainRegressionCompat;
import net.p3pp3rf1y.devclientautomation.compat.sable.SableRegressionCompat;
import net.p3pp3rf1y.sophisticatedcore.compat.CompatInfo;
import net.p3pp3rf1y.sophisticatedcore.compat.CompatRegistry;

public final class ModCompat {
	private ModCompat() {
	}

	public static void register() {
		// Keep Sable class loading inside the factory so clients without the mod can start.
		CompatRegistry.registerCompat(new CompatInfo("sable"), () -> modBus -> new SableRegressionCompat());
		CompatRegistry.registerCompat(new CompatInfo("create"), () -> modBus -> new CreateTrainRegressionCompat());
	}
}
