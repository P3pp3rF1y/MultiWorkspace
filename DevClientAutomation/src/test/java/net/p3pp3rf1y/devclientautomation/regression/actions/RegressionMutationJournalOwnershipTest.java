package net.p3pp3rf1y.devclientautomation.regression.actions;

import net.minecraft.SharedConstants;
import net.minecraft.core.component.DataComponentMap;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtIo;
import net.minecraft.server.Bootstrap;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.storage.LevelResource;
import net.p3pp3rf1y.sophisticatedcore.init.ModCoreDataComponents;
import net.p3pp3rf1y.sophisticatedstorage.init.ModBlocks;
import net.p3pp3rf1y.sophisticatedstorageinmotion.entity.IMovingStorageEntity;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.withSettings;

class RegressionMutationJournalOwnershipTest {
	@TempDir
	Path directory;
	private ServerPlayer player;
	private ServerLevel level;

	@BeforeAll
	static void bootstrap() {
		SharedConstants.tryDetectVersion();
		Bootstrap.bootStrap();
		for (Item item : List.of(ModBlocks.GOLD_TANK_ITEM.get())) {
			item.builtInRegistryHolder().bindComponents(DataComponentMap.EMPTY);
		}
	}

	@BeforeEach
	void setUp() {
		MinecraftServer server = mock(MinecraftServer.class);
		player = mock(ServerPlayer.class);
		level = mock(ServerLevel.class);
		when(player.level()).thenReturn(level);
		when(level.getServer()).thenReturn(server);
		when(server.getWorldPath(LevelResource.ROOT)).thenReturn(directory);
		when(server.getLevel(Level.OVERWORLD)).thenReturn(level);
		when(level.dimension()).thenReturn(Level.OVERWORLD);
		player.containerMenu = mock(AbstractContainerMenu.class);
	}

	@Test
	void openRecoversOnlyDelayedEntitiesCarryingThePersistedPrivateFixtureIdentity() throws IOException {
		UUID ownedStorage = UUID.randomUUID();
		Entity owned = movingEntity(ownedStorage);
		Entity unrelatedArrival = movingEntity(UUID.randomUUID());
		when(level.getAllEntities()).thenReturn(List.of(unrelatedArrival, owned));
		writeJournal(ownedStorage, true, false);

		IllegalStateException exception = assertThrows(IllegalStateException.class, () -> RegressionMutationJournal.open(player, "next"));

		assertTrue(exception.getMessage().contains("container"));
		verify(owned).discard();
		verify(unrelatedArrival, never()).discard();
		assertFalse(Files.exists(journalPath()));
	}

	@Test
	void openDoesNotClaimUnrelatedArrivalsFromLegacyProximityScopes() throws IOException {
		Entity unrelatedArrival = movingEntity(UUID.randomUUID());
		when(level.getAllEntities()).thenReturn(List.of(unrelatedArrival));
		writeJournal(UUID.randomUUID(), false, true);

		assertThrows(IllegalStateException.class, () -> RegressionMutationJournal.open(player, "next"));

		verify(unrelatedArrival, never()).discard();
		assertFalse(Files.exists(journalPath()));
	}

	@Test
	void openRetainsRecoveryDataRatherThanClaimingAnUnprovenStorageIdentity() throws IOException {
		UUID unproven = UUID.randomUUID();
		Entity unrelated = movingEntity(unproven);
		when(level.getAllEntities()).thenReturn(List.of(unrelated));
		writeJournal(unproven, false, false);

		IllegalStateException exception = assertThrows(IllegalStateException.class, () -> RegressionMutationJournal.open(player, "next"));

		assertTrue(exception.getMessage().contains("Unproven delayed storage spawn"));
		verify(unrelated, never()).discard();
		assertTrue(Files.exists(journalPath()));
	}

	private Entity movingEntity(UUID storageId) {
		Entity entity = mock(Entity.class, withSettings().extraInterfaces(IMovingStorageEntity.class));
		UUID entityId = UUID.randomUUID();
		ItemStack storage = new ItemStack(ModBlocks.GOLD_TANK_ITEM.get());
		storage.set(ModCoreDataComponents.STORAGE_UUID, storageId);
		doReturn(EntityTypes.MINECART).when(entity).getType();
		when(entity.getUUID()).thenReturn(entityId);
		when(entity.level()).thenReturn(level);
		when(((IMovingStorageEntity) entity).getStorageItem()).thenReturn(storage);
		when(level.getEntity(entityId)).thenReturn(entity);
		return entity;
	}

	private void writeJournal(UUID storageId, boolean proven, boolean legacy) throws IOException {
		CompoundTag root = new CompoundTag();
		root.putString("runId", "interrupted-placement");
		CompoundTag spawn = new CompoundTag();
		spawn.putString("dimension", "minecraft:overworld");
		spawn.putString("type", BuiltInRegistries.ENTITY_TYPE.getKey(EntityTypes.MINECART).toString());
		spawn.putString("storageId", storageId.toString());
		ListTag spawns = new ListTag();
		spawns.add(spawn);
		root.put(legacy ? "entityCreationScopes" : "pendingStorageSpawns", spawns);
		if (proven) {
			ListTag identities = new ListTag();
			CompoundTag identity = new CompoundTag();
			identity.putString("storageId", storageId.toString());
			identities.add(identity);
			root.put("createdStorageIds", identities);
		}
		NbtIo.writeCompressed(root, journalPath());
	}

	private Path journalPath() {
		return directory.resolve("dev-client-regression-recovery.nbt");
	}
}
