package net.p3pp3rf1y.devclientautomation.regression.actions;

import net.minecraft.SharedConstants;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtIo;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.Bootstrap;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.ServerPlayerGameMode;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.InventoryMenu;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.storage.LevelResource;
import net.p3pp3rf1y.devclientautomation.DevClientAutomation;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.lang.reflect.Field;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class RegressionMutationJournalExternalResourceTest {
	@TempDir
	Path directory;

	@BeforeAll
	static void bootstrap() {
		SharedConstants.tryDetectVersion();
		Bootstrap.bootStrap();
	}

	@Test
	void recordExternalResourcePersistsDefensiveCopy() throws IOException {
		ServerPlayer player = journalPlayer();
		RegressionMutationJournal journal = RegressionMutationJournal.open(player, "external-api");
		ResourceLocation type = uniqueType();
		CompoundTag initial = state("phase", "pending");

		UUID id = journal.recordExternalResource(type, initial);
		CompoundTag persistedImmediately = externalResources().getCompound(0);
		initial.putString("phase", "mutated");
		journal.createStorageIdentity();
		CompoundTag recorded = externalResources().getCompound(0);

		assertEquals("pending", persistedImmediately.getCompound("state").getString("phase"));
		assertEquals(id, recorded.getUUID("id"));
		assertEquals(type.toString(), recorded.getString("type"));
		assertEquals("pending", recorded.getCompound("state").getString("phase"));
	}

	@Test
	void updateExternalResourcePersistsDefensiveCopy() throws IOException {
		RegressionMutationJournal journal = RegressionMutationJournal.open(journalPlayer(), "external-update");
		UUID id = journal.recordExternalResource(uniqueType(), state("phase", "pending"));
		CompoundTag updated = state("phase", "deleting");

		journal.updateExternalResource(id, updated, unrecorded -> {
			throw new AssertionError("A persisted resource must not be compensated");
		});
		CompoundTag persistedImmediately = externalResources().getCompound(0);
		updated.putString("phase", "mutated");
		journal.createStorageIdentity();

		assertEquals("deleting", persistedImmediately.getCompound("state").getString("phase"));
		assertEquals("deleting", externalResources().getCompound(0).getCompound("state").getString("phase"));
	}

	@Test
	void updateExternalResourceRejectsUnknownId() {
		RegressionMutationJournal journal = RegressionMutationJournal.open(journalPlayer(), "external-unknown");
		UUID unknown = UUID.randomUUID();
		CompoundTag updated = state("phase", "none");

		IllegalStateException failure = assertThrows(IllegalStateException.class, () -> journal.updateExternalResource(unknown, updated));

		assertEquals("Unknown external resource " + unknown, failure.getMessage());
	}

	@Test
	void recordExternalResourceRollsBackWhenPersistenceFails() throws IOException {
		RegressionMutationJournal journal = RegressionMutationJournal.open(journalPlayer(), "record-rollback");
		Files.createDirectory(tempPath());

		assertThrows(IllegalStateException.class, () -> journal.recordExternalResource(uniqueType(), state("phase", "pending")));

		Files.delete(tempPath());
		journal.createStorageIdentity();

		assertTrue(externalResources().isEmpty());
	}

	@Test
	void updateExternalResourceRollsBackWhenPersistenceFails() throws IOException {
		RegressionMutationJournal journal = RegressionMutationJournal.open(journalPlayer(), "update-rollback");
		UUID id = journal.recordExternalResource(uniqueType(), state("phase", "pending"));
		Files.createDirectory(tempPath());

		assertThrows(IllegalStateException.class, () -> journal.updateExternalResource(id, state("phase", "deleting")));

		Files.delete(tempPath());
		journal.createStorageIdentity();

		assertEquals("pending", externalResources().getCompound(0).getCompound("state").getString("phase"));
	}

	@Test
	void failedResourceClaimCompensatesAndKeepsPersistenceFailurePrimary() throws IOException {
		RegressionMutationJournal journal = RegressionMutationJournal.open(journalPlayer(), "claim-compensation");
		UUID owner = UUID.randomUUID();
		UUID train = UUID.randomUUID();
		CompoundTag initial = new CompoundTag();
		initial.putUUID("owner", owner);
		UUID id = journal.recordExternalResource(uniqueType(), initial);
		CompoundTag claimed = initial.copy();
		claimed.putUUID("train", train);
		Files.createDirectory(tempPath());
		IllegalStateException cleanupFailure = new IllegalStateException("cleanup failed");

		IllegalStateException failure = assertThrows(IllegalStateException.class, () -> journal.updateExternalResource(id, claimed, unrecorded -> {
			assertEquals(owner, unrecorded.getUUID("owner"));
			assertEquals(train, unrecorded.getUUID("train"));
			throw cleanupFailure;
		}));

		assertTrue(failure.getMessage().contains("Could not persist recovery journal"));
		assertEquals(1, failure.getSuppressed().length);
		assertSame(cleanupFailure, failure.getSuppressed()[0]);
		Files.delete(tempPath());
		journal.createStorageIdentity();
		assertEquals(initial, externalResources().getCompound(0).getCompound("state"));
	}

	@Test
	void openWithMissingCleanerPreventsOrdinaryEntityRecoveryAndRetainsJournal() throws IOException {
		ServerPlayer player = journalPlayer();
		RegressionMutationJournal journal = RegressionMutationJournal.open(player, "missing-cleaner");
		Entity entity = recordedEntity(player.serverLevel());
		journal.recordCreatedEntity(entity);
		journal.recordExternalResource(uniqueType(), state("phase", "pending"));
		CompoundTag expected = root();

		IllegalStateException failure = assertThrows(IllegalStateException.class, () -> RegressionMutationJournal.open(player, "next"));

		assertTrue(failure.getMessage().contains("No external resource cleaner"));
		verify(entity, never()).discard();
		assertEquals(expected, root());
	}

	@Test
	void openWithThrowingCleanerPreventsOrdinaryEntityRecoveryAndRetainsJournal() throws IOException {
		ServerPlayer player = journalPlayer();
		RegressionMutationJournal journal = RegressionMutationJournal.open(player, "throwing-cleaner");
		Entity entity = recordedEntity(player.serverLevel());
		ResourceLocation type = uniqueType();
		journal.recordCreatedEntity(entity);
		journal.recordExternalResource(type, state("phase", "pending"));
		RegressionMutationJournal.registerExternalResourceCleaner(type, (cleanerPlayer, state, update) -> {
			throw new IllegalStateException("owned cleanup not confirmed");
		});
		CompoundTag expected = root();

		IllegalStateException failure = assertThrows(IllegalStateException.class, () -> RegressionMutationJournal.open(player, "next"));

		assertTrue(failure.getMessage().contains("owned cleanup not confirmed"));
		verify(entity, never()).discard();
		assertEquals(expected, root());
	}

	@Test
	void openWithCleanerUpdateThenFailurePersistsProgressBeforeOrdinaryEntityRecovery() throws IOException {
		ServerPlayer player = journalPlayer();
		RegressionMutationJournal journal = RegressionMutationJournal.open(player, "cleaner-update");
		Entity entity = recordedEntity(player.serverLevel());
		ResourceLocation type = uniqueType();
		journal.recordCreatedEntity(entity);
		journal.recordExternalResource(type, state("phase", "pending"));
		RegressionMutationJournal.registerExternalResourceCleaner(type, (cleanerPlayer, state, update) -> {
			update.accept(state("phase", "deleting"));
			throw new IllegalStateException("owned cleanup not confirmed");
		});

		IllegalStateException failure = assertThrows(IllegalStateException.class, () -> RegressionMutationJournal.open(player, "next"));

		assertTrue(failure.getMessage().contains("owned cleanup not confirmed"));
		assertEquals("deleting", externalResources().getCompound(0).getCompound("state").getString("phase"));
		verify(entity, never()).discard();
	}

	@Test
	void openWithSuccessfulCleanerPersistsEnvelopeRemovalBeforeEntityRecovery() throws IOException {
		ServerPlayer player = journalPlayer();
		RegressionMutationJournal journal = RegressionMutationJournal.open(player, "successful-cleaner");
		Entity entity = recordedEntity(player.serverLevel());
		ResourceLocation type = uniqueType();
		journal.recordCreatedEntity(entity);
		journal.recordExternalResource(type, state("phase", "pending"));
		RegressionMutationJournal.registerExternalResourceCleaner(type, (cleanerPlayer, state, update) -> {
		});
		AtomicBoolean envelopeRemovedBeforeDiscard = new AtomicBoolean();
		doAnswer(invocation -> {
			envelopeRemovedBeforeDiscard.set(externalResources().isEmpty());
			return null;
		}).when(entity).discard();

		RegressionMutationJournal.open(player, "next");

		verify(entity).discard();
		assertTrue(envelopeRemovedBeforeDiscard.get());
		assertTrue(Files.exists(path()));
	}

	@Test
	void openRecoversRecordedEntityWhenExternalResourcesFieldIsAbsent() throws IOException {
		ServerPlayer player = journalPlayer();
		RegressionMutationJournal journal = RegressionMutationJournal.open(player, "legacy");
		Entity entity = recordedEntity(player.serverLevel());
		journal.recordCreatedEntity(entity);
		CompoundTag legacy = root();
		legacy.remove("externalResources");
		NbtIo.writeCompressed(legacy, path().toFile());

		RegressionMutationJournal.open(player, "next");

		verify(entity).discard();
		assertTrue(Files.exists(path()));
		assertEquals("next", root().getString("runId"));
	}

	private ServerPlayer journalPlayer() {
		MinecraftServer server = mock(MinecraftServer.class);
		ServerLevel level = mock(ServerLevel.class);
		ServerPlayer player = mock(ServerPlayer.class);
		Inventory inventory = mock(Inventory.class);
		InventoryMenu menu = mock(InventoryMenu.class);
		Slot craftingSlot = mock(Slot.class);
		ServerPlayerGameMode gameMode = mock(ServerPlayerGameMode.class);
		player.containerMenu = menu;
		setFinalPlayerField(player, "inventoryMenu", menu);
		setFinalPlayerField(player, "gameMode", gameMode);
		player.connection = mock(ServerGamePacketListenerImpl.class);
		when(player.getUUID()).thenReturn(UUID.randomUUID());
		when(player.getInventory()).thenReturn(inventory);
		when(inventory.save(any(ListTag.class))).thenAnswer(invocation -> invocation.getArgument(0));
		when(gameMode.getGameModeForPlayer()).thenReturn(GameType.SURVIVAL);
		when(menu.getCarried()).thenReturn(ItemStack.EMPTY);
		when(menu.getSlot(anyInt())).thenReturn(craftingSlot);
		when(craftingSlot.getItem()).thenReturn(ItemStack.EMPTY);
		when(player.getActiveEffects()).thenReturn(List.of());
		when(server.getWorldPath(LevelResource.ROOT)).thenReturn(directory);
		when(server.getLevel(Level.OVERWORLD)).thenReturn(level);
		when(level.dimension()).thenReturn(Level.OVERWORLD);
		when(player.getServer()).thenReturn(server);
		when(player.serverLevel()).thenReturn(level);
		return player;
	}

	private void setFinalPlayerField(ServerPlayer player, String name, Object value) {
		try {
			Field field = ServerPlayer.class.getField(name);
			field.setAccessible(true);
			field.set(player, value);
		} catch (ReflectiveOperationException exception) {
			throw new AssertionError("Could not initialize test player field " + name, exception);
		}
	}

	private Entity recordedEntity(ServerLevel level) {
		Entity entity = mock(Entity.class);
		UUID id = UUID.randomUUID();
		when(entity.getUUID()).thenReturn(id);
		when(entity.level()).thenReturn(level);
		when(level.dimension()).thenReturn(Level.OVERWORLD);
		when(level.getEntity(id)).thenReturn(entity);
		return entity;
	}

	private ResourceLocation uniqueType() {
		return new ResourceLocation(DevClientAutomation.MOD_ID, "external-" + UUID.randomUUID());
	}

	private CompoundTag state(String key, String value) {
		CompoundTag state = new CompoundTag();
		state.putString(key, value);
		return state;
	}

	private CompoundTag root() throws IOException {
		return NbtIo.readCompressed(path().toFile());
	}

	private ListTag externalResources() throws IOException {
		return root().getList("externalResources", 10);
	}

	private Path path() {
		return directory.resolve("dev-client-regression-recovery.nbt");
	}

	private Path tempPath() {
		return path().resolveSibling(path().getFileName() + ".tmp");
	}

}
