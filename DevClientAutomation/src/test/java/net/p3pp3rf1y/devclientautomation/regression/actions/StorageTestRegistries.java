package net.p3pp3rf1y.devclientautomation.regression.actions;

import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.Block;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.GameData;
import net.minecraftforge.registries.IForgeRegistry;
import net.minecraftforge.registries.RegistryObject;
import net.p3pp3rf1y.sophisticatedstorage.init.ModBlocks;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Map;
import java.util.function.Supplier;

final class StorageTestRegistries {
	private static final ResourceLocation GOLD_TANK_ID = new ResourceLocation("sophisticatedstorage", "gold_tank");
	private static boolean installed;

	private StorageTestRegistries() {
	}

	static void installGoldTankItem() {
		if (installed) {
			return;
		}
		installed = true;
		GameData.unfreezeData();
		register(ModBlocks.BLOCKS, ForgeRegistries.BLOCKS);
		register(ModBlocks.ITEMS, ForgeRegistries.ITEMS);
	}

	@SuppressWarnings("unchecked")
	private static <T> void register(DeferredRegister<T> deferredRegister, IForgeRegistry<T> registry) {
		try {
			unfreeze(registry);
			Field entriesField = DeferredRegister.class.getDeclaredField("entries");
			entriesField.setAccessible(true);
			Map<RegistryObject<T>, Supplier<? extends T>> entries = (Map<RegistryObject<T>, Supplier<? extends T>>) entriesField.get(deferredRegister);
			Map.Entry<RegistryObject<T>, Supplier<? extends T>> entry = entries.entrySet().stream()
					.filter(candidate -> candidate.getKey().getId().equals(GOLD_TANK_ID)).findFirst()
					.orElseThrow(() -> new IllegalStateException("Missing gold tank test registry entry"));
			RegistryObject<T> registryObject = entry.getKey();
			T value = registry.containsKey(GOLD_TANK_ID) ? registry.getValue(GOLD_TANK_ID) : entry.getValue().get();
			if (!registry.containsKey(GOLD_TANK_ID)) {
				registry.register(GOLD_TANK_ID, value);
			}
			registerVanilla(GOLD_TANK_ID, value);
			setField(registryObject, "value", value);
			setField(registryObject, "holder", registry.getHolder(GOLD_TANK_ID).orElse(null));
		} catch (ReflectiveOperationException e) {
			throw new IllegalStateException("Unable to initialize gold tank test registry", e);
		}
	}

	private static void unfreeze(IForgeRegistry<?> registry) throws ReflectiveOperationException {
		Method method = registry.getClass().getDeclaredMethod("unfreeze");
		method.setAccessible(true);
		method.invoke(registry);
	}

	private static <T> void registerVanilla(ResourceLocation id, T value) {
		if (value instanceof Block block && !BuiltInRegistries.BLOCK.containsKey(id)) {
			Registry.register(BuiltInRegistries.BLOCK, id, block);
		} else if (value instanceof Item item && !BuiltInRegistries.ITEM.containsKey(id)) {
			Registry.register(BuiltInRegistries.ITEM, id, item);
		}
	}

	private static void setField(Object target, String name, Object value) throws ReflectiveOperationException {
		Field field = target.getClass().getDeclaredField(name);
		field.setAccessible(true);
		field.set(target, value);
	}
}
