package net.p3pp3rf1y.devclientautomation.compat.sable;

import net.neoforged.bus.api.IEventBus;
import net.p3pp3rf1y.devclientautomation.DevClientAutomation;
import net.p3pp3rf1y.devclientautomation.regression.actions.RegressionMutationJournal;
import net.p3pp3rf1y.sophisticatedcore.compat.ICompat;

public final class SableRegressionCompat implements ICompat {
	@Override
	public void init(IEventBus modBus) {
		// Journal recovery must work before any Sable action starts.
		RegressionMutationJournal.registerExternalResourceCleaner(SableSubLevelCleaner.TYPE, SableSubLevelCleaner::clean);
	}

	@Override
	public void setup() {
		DevClientAutomation.getLogger().debug("Registered Sable disposable-runtime regression cleaner");
	}
}
