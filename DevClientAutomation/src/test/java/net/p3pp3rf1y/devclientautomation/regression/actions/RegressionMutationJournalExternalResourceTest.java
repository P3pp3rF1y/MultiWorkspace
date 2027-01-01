package net.p3pp3rf1y.devclientautomation.regression.actions;

import com.mojang.authlib.GameProfile;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.UUIDUtil;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.resources.Identifier;
import net.minecraft.server.Bootstrap;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.ServerPlayerGameMode;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.server.players.PlayerList;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.CraftingRecipe;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.crafting.RecipeManager;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.storage.LevelResource;
import net.p3pp3rf1y.devclientautomation.DevClientAutomation;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.ArgumentMatchers;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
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
		JournalTestPlayer player = journalPlayer();
		RegressionMutationJournal journal = RegressionMutationJournal.open(player, "external-api");
		Identifier type = uniqueType();
		CompoundTag initial = state("phase", "pending");

		UUID id = journal.recordExternalResource(type, initial);
		CompoundTag persistedImmediately = externalResources().getCompoundOrEmpty(0);
		initial.putString("phase", "mutated");
		// A later write must still use the journal's private copy, not the caller's mutated tag.
		journal.createStorageIdentity();
		CompoundTag recorded = externalResources().getCompoundOrEmpty(0);

		assertEquals("pending", persistedImmediately.getCompoundOrEmpty("state").getStringOr("phase", ""));
		assertEquals(id.toString(), recorded.getStringOr("id", ""));
		assertEquals(type.toString(), recorded.getStringOr("type", ""));
		assertEquals("pending", recorded.getCompoundOrEmpty("state").getStringOr("phase", ""));
	}

	@Test
	void updateExternalResourcePersistsDefensiveCopy() throws IOException {
		RegressionMutationJournal journal = RegressionMutationJournal.open(journalPlayer(), "external-update");
		UUID id = journal.recordExternalResource(uniqueType(), state("phase", "pending"));
		CompoundTag updated = state("phase", "deleting");

		journal.updateExternalResource(id, updated, unrecorded -> {
			throw new AssertionError("A persisted resource must not be compensated");
		});
		CompoundTag persistedImmediately = externalResources().getCompoundOrEmpty(0);
		updated.putString("phase", "mutated");
		// Force another write to expose any alias retained by updateExternalResource.
		journal.createStorageIdentity();

		assertEquals("deleting", persistedImmediately.getCompoundOrEmpty("state").getStringOr("phase", ""));
		assertEquals("deleting", externalResources().getCompoundOrEmpty(0).getCompoundOrEmpty("state").getStringOr("phase", ""));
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

		assertEquals("pending", externalResources().getCompoundOrEmpty(0).getCompoundOrEmpty("state").getStringOr("phase", ""));
	}

	@Test
	void failedResourceClaimCompensatesAndKeepsPersistenceFailurePrimary() throws IOException {
		RegressionMutationJournal journal = RegressionMutationJournal.open(journalPlayer(), "claim-compensation");
		UUID owner = UUID.randomUUID();
		UUID train = UUID.randomUUID();
		CompoundTag initial = new CompoundTag();
		initial.store("owner", UUIDUtil.CODEC, owner);
		UUID id = journal.recordExternalResource(uniqueType(), initial);
		CompoundTag claimed = initial.copy();
		claimed.store("train", UUIDUtil.CODEC, train);
		Files.createDirectory(tempPath());
		IllegalStateException cleanupFailure = new IllegalStateException("cleanup failed");

		IllegalStateException failure = assertThrows(IllegalStateException.class, () -> journal.updateExternalResource(id, claimed, unrecorded -> {
			assertEquals(owner, unrecorded.read("owner", UUIDUtil.CODEC).orElseThrow());
			assertEquals(train, unrecorded.read("train", UUIDUtil.CODEC).orElseThrow());
			throw cleanupFailure;
		}));

		assertTrue(failure.getMessage().contains("Could not persist recovery journal"));
		assertEquals(1, failure.getSuppressed().length);
		assertSame(cleanupFailure, failure.getSuppressed()[0]);
		Files.delete(tempPath());
		journal.createStorageIdentity();
		assertEquals(initial, externalResources().getCompoundOrEmpty(0).getCompoundOrEmpty("state"));
	}

	@Test
	void openWithMissingCleanerPreventsOrdinaryEntityRecoveryAndRetainsJournal() throws IOException {
		JournalTestPlayer player = journalPlayer();
		RegressionMutationJournal journal = RegressionMutationJournal.open(player, "missing-cleaner");
		Entity entity = recordedEntity(player.testLevel);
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
		JournalTestPlayer player = journalPlayer();
		RegressionMutationJournal journal = RegressionMutationJournal.open(player, "throwing-cleaner");
		Entity entity = recordedEntity(player.testLevel);
		Identifier type = uniqueType();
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
		JournalTestPlayer player = journalPlayer();
		RegressionMutationJournal journal = RegressionMutationJournal.open(player, "cleaner-update");
		Entity entity = recordedEntity(player.testLevel);
		Identifier type = uniqueType();
		journal.recordCreatedEntity(entity);
		journal.recordExternalResource(type, state("phase", "pending"));
		RegressionMutationJournal.registerExternalResourceCleaner(type, (cleanerPlayer, state, update) -> {
			update.accept(state("phase", "deleting"));
			throw new IllegalStateException("owned cleanup not confirmed");
		});

		IllegalStateException failure = assertThrows(IllegalStateException.class, () -> RegressionMutationJournal.open(player, "next"));

		assertTrue(failure.getMessage().contains("owned cleanup not confirmed"));
		assertEquals("deleting", externalResources().getCompoundOrEmpty(0).getCompoundOrEmpty("state").getStringOr("phase", ""));
		verify(entity, never()).discard();
	}

	@Test
	void openWithSuccessfulCleanerPersistsEnvelopeRemovalBeforeEntityRecovery() throws IOException {
		JournalTestPlayer player = journalPlayer();
		RegressionMutationJournal journal = RegressionMutationJournal.open(player, "successful-cleaner");
		Entity entity = recordedEntity(player.testLevel);
		Identifier type = uniqueType();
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
		JournalTestPlayer player = journalPlayer();
		RegressionMutationJournal journal = RegressionMutationJournal.open(player, "legacy");
		Entity entity = recordedEntity(player.testLevel);
		journal.recordCreatedEntity(entity);
		CompoundTag legacy = root();
		legacy.remove("externalResources");
		NbtIo.writeCompressed(legacy, path());

		RegressionMutationJournal.open(player, "next");

		verify(entity).discard();
		assertTrue(Files.exists(path()));
		assertEquals("next", root().getStringOr("runId", ""));
	}

	private JournalTestPlayer journalPlayer() {
		MinecraftServer server = mock(MinecraftServer.class);
		ServerLevel level = mock(ServerLevel.class);
		ServerPlayerGameMode gameMode = mock(ServerPlayerGameMode.class);
		PlayerList playerList = mock(PlayerList.class);
		RecipeManager recipeManager = mock(RecipeManager.class);
		when(server.getWorldPath(LevelResource.ROOT)).thenReturn(directory);
		when(server.getPlayerList()).thenReturn(playerList);
		when(server.createGameModeForPlayer(any())).thenReturn(gameMode);
		when(server.getLevel(Level.OVERWORLD)).thenReturn(level);
		when(server.getRecipeManager()).thenReturn(recipeManager);
		when(level.getServer()).thenReturn(server);
		when(recipeManager.getRecipeFor(eq(RecipeType.CRAFTING), any(CraftingInput.class), any(Level.class),
				ArgumentMatchers.<RecipeHolder<CraftingRecipe>>any())).thenReturn(Optional.empty());
		when(gameMode.getGameModeForPlayer()).thenReturn(GameType.SURVIVAL);
		when(level.dimension()).thenReturn(Level.OVERWORLD);
		when(level.registryAccess()).thenReturn(RegistryAccess.fromRegistryOfRegistries(BuiltInRegistries.REGISTRY));
		JournalTestPlayer player = new JournalTestPlayer(server, level);
		player.connection = mock(ServerGamePacketListenerImpl.class);
		return player;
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

	private Identifier uniqueType() {
		return Identifier.fromNamespaceAndPath(DevClientAutomation.MOD_ID, "external-" + UUID.randomUUID());
	}

	private CompoundTag state(String key, String value) {
		CompoundTag state = new CompoundTag();
		state.putString(key, value);
		return state;
	}

	private CompoundTag root() throws IOException {
		return NbtIo.readCompressed(path(), NbtAccounter.create(64 * 1024 * 1024));
	}

	private ListTag externalResources() throws IOException {
		return root().getListOrEmpty("externalResources");
	}

	private Path path() {
		return directory.resolve("dev-client-regression-recovery.nbt");
	}

	private Path tempPath() {
		return path().resolveSibling(path().getFileName() + ".tmp");
	}

	private static final class JournalTestPlayer extends ServerPlayer {
		private final ServerLevel testLevel;

		private JournalTestPlayer(MinecraftServer server, ServerLevel level) {
			super(server, level, new GameProfile(UUID.randomUUID(), "journal-test"), ClientInformation.createDefault());
			testLevel = level;
		}

		@Override
		public BlockPos adjustSpawnLocation(ServerLevel level, BlockPos position) {
			return position;
		}
	}
}
