package net.p3pp3rf1y.devclientautomation.platform.neoforge;

import net.neoforged.fml.ModList;

import java.util.Optional;

public final class NeoForgeLoadedModLookup {
	private NeoForgeLoadedModLookup() {
	}

	public static boolean isLoaded(String modId) {
		return ModList.get().isLoaded(modId);
	}

	public static Optional<String> version(String modId) {
		return ModList.get().getModContainerById(modId).map(container -> container.getModInfo().getVersion().toString());
	}
}
