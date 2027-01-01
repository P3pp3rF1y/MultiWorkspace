package net.p3pp3rf1y.devclientautomation.regression.actions;

import com.simibubi.create.AllMountedStorageTypes;
import com.simibubi.create.content.contraptions.MountedStorageManager;
import com.simibubi.create.content.logistics.depot.storage.DepotMountedStorage;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;

import java.util.List;

record CarriageDepot(BlockPos pos, DepotMountedStorage storage) {
	static List<CarriageDepot> find(MountedStorageManager manager) {
		return manager.getAllItemStorages().entrySet().stream()
				.filter(entry -> entry.getValue() instanceof DepotMountedStorage && entry.getValue().type == AllMountedStorageTypes.DEPOT.get())
				.map(entry -> new CarriageDepot(entry.getKey(), (DepotMountedStorage) entry.getValue())).toList();
	}

	static Item requireItem(ResourceLocation id) {
		return BuiltInRegistries.ITEM.getOptional(id).filter(item -> item != Items.AIR)
				.orElseThrow(() -> RegressionActionFailure.infrastructure("Expected a registered non-air depot item, got " + id));
	}
}
