package net.p3pp3rf1y.devclientautomation.regression.actions;

import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.nbt.Tag;
import net.minecraft.network.protocol.game.ClientboundSetCarriedItemPacket;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraft.world.phys.AABB;
import net.p3pp3rf1y.sophisticatedcore.linkedstorage.LinkedStorageEndpointData;
import net.p3pp3rf1y.sophisticatedcore.linkedstorage.LinkedStorageGroupsSavedData;
import net.p3pp3rf1y.sophisticatedcore.util.NBTHelper;
import net.p3pp3rf1y.sophisticatedstorage.Config;
import net.p3pp3rf1y.sophisticatedstorage.block.StorageWrapper;
import net.p3pp3rf1y.sophisticatedstorage.block.TankBlockEntity;
import net.p3pp3rf1y.sophisticatedstorageinmotion.entity.IMovingStorageEntity;

import javax.annotation.Nullable;

import java.io.IOException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.WeakHashMap;
import java.util.function.Consumer;
import java.util.stream.Collectors;

/** Write-ahead world mutation record, independent of the reusable test cell. Server thread only. */
public final class RegressionMutationJournal {
	private static final String FILE_NAME = "dev-client-regression-recovery.nbt";
	private final Path path;
	private final String runId;
	private final Map<String, CompoundTag> blocks = new LinkedHashMap<>();
	private final Map<String, CompoundTag> entities = new LinkedHashMap<>();
	private final Set<UUID> createdStorageIds = new LinkedHashSet<>();
	private final Map<UUID, CompoundTag> pendingStorageSpawns = new LinkedHashMap<>();
	private final Map<String, CompoundTag> gameRules = new LinkedHashMap<>();
	private final Map<UUID, CompoundTag> createdTankGroups = new LinkedHashMap<>();
	private static final String EXTERNAL_RESOURCES_TAG = "externalResources";
	private static final Map<ResourceLocation, ExternalResourceCleaner> EXTERNAL_RESOURCE_CLEANERS = new LinkedHashMap<>();
	private final Map<UUID, CompoundTag> externalResources = new LinkedHashMap<>();
	// ConfigValue.set only changes this process; normal cleanup restores it and a restart reloads the file value.
	@Nullable
	private Boolean storageDropPacked;
	private CompoundTag playerSnapshot;
	private CompoundTag playerConditionSnapshot;
	private CompoundTag preparedPlayer;
	private boolean committingVerification;
	private PlayerStatePolicy playerState = PlayerStatePolicy.ISOLATED;
	private String checkpointId = "";
	private Map<String, Object> diagnostics = new LinkedHashMap<>();
	private static final Map<MinecraftServer, UUID> SERVER_BOOTS = new WeakHashMap<>();

	private RegressionMutationJournal(Path path, String runId) {
		this.path = path;
		this.runId = runId;
	}

	public static void registerExternalResourceCleaner(ResourceLocation type, ExternalResourceCleaner cleaner) {
		EXTERNAL_RESOURCE_CLEANERS.put(type, cleaner);
	}

	public UUID recordExternalResource(ResourceLocation type, CompoundTag state) {
		UUID id = UUID.randomUUID();
		CompoundTag envelope = new CompoundTag();
		envelope.putUUID("id", id);
		envelope.putString("type", type.toString());
		envelope.put("state", state.copy());
		externalResources.put(id, envelope);
		try {
			persist();
		} catch (RuntimeException e) {
			externalResources.remove(id);
			throw e;
		}
		return id;
	}

	public void updateExternalResource(UUID id, CompoundTag state) {
		CompoundTag envelope = externalResources.get(id);
		if (envelope == null) {
			throw new IllegalStateException("Unknown external resource " + id);
		}
		CompoundTag previous = envelope.getCompound("state").copy();
		envelope.put("state", state.copy());
		try {
			persist();
		} catch (RuntimeException e) {
			envelope.put("state", previous);
			throw e;
		}
	}

	// If a newly created resource cannot be recorded, compensate while its exact identity is still known.
	void updateExternalResource(UUID id, CompoundTag state, Consumer<CompoundTag> compensate) {
		try {
			updateExternalResource(id, state);
		} catch (RuntimeException failure) {
			try {
				compensate.accept(state);
			} catch (RuntimeException | Error cleanupFailure) {
				if (cleanupFailure != failure) {
					failure.addSuppressed(cleanupFailure);
				}
			}
			throw failure;
		}
	}

	public static RegressionMutationJournal open(ServerPlayer player, String runId) {
		return open(player, runId, PlayerStatePolicy.ISOLATED, "", new LinkedHashMap<>());
	}

	public static RegressionMutationJournal open(ServerPlayer player, String runId, PlayerStatePolicy policy, String checkpointId,
			Map<String, Object> diagnostics) {
		Path path = player.getServer().getWorldPath(LevelResource.ROOT).resolve(FILE_NAME);
		if (Files.exists(path)) {
			read(path).finish(player, null, false);
		}
		if (player.containerMenu != player.inventoryMenu) {
			throw new IllegalStateException("Close the active container before starting a regression; its transient inputs are not journal-owned");
		}
		RegressionMutationJournal journal = new RegressionMutationJournal(path, runId);
		journal.playerState = policy;
		journal.checkpointId = checkpointId;
		journal.diagnostics = diagnostics;
		Path checkpointPath = journal.checkpointPath();
		UUID boot = SERVER_BOOTS.computeIfAbsent(player.getServer(), server -> UUID.randomUUID());
		diagnostics.put("serverBootId", boot.toString());
		if (policy == PlayerStatePolicy.CHECKPOINT_VERIFY) {
			CompoundTag checkpoint = readTag(checkpointPath);
			RestartProvenance.validateToken(checkpoint.getUUID("token").toString(), String.valueOf(diagnostics.getOrDefault("expectedPreparationToken", "")));
			RestartProvenance.validate(checkpoint.getString("checkpoint"), checkpointId, checkpoint.getString("world"),
					path.getParent().toAbsolutePath().toString(), checkpoint.getUUID("player"), player.getUUID(), checkpoint.getUUID("boot"), boot);
			CompoundTag preparedPlayer = normalizeEmptyStackSnapshots(checkpoint.getCompound("preparedPlayer"));
			CompoundTag currentPlayer = snapshotPlayer(player);
			if (!preparedPlayer.equals(currentPlayer)) {
				throw new IllegalStateException(
						"Restart checkpoint player inventory/endpoints differ from preparation: prepared=" + preparedPlayer + "; current=" + currentPlayer);
			}
			journal.playerSnapshot = normalizeEmptyStackSnapshots(checkpoint.getCompound("originalPlayer"));
			journal.playerConditionSnapshot = checkpoint.contains("originalPlayerConditions", 10)
					? checkpoint.getCompound("originalPlayerConditions").copy()
					: null;
			journal.preparedPlayer = preparedPlayer;
			diagnostics.put("restartPreparationToken", checkpoint.getUUID("token").toString());
			diagnostics.put("restartPreparationBootId", checkpoint.getUUID("boot").toString());
		} else {
			if (Files.exists(checkpointPath)) {
				throw new IllegalStateException("A retained restart checkpoint must be verified before another test");
			}
			journal.playerSnapshot = snapshotPlayer(player);
			journal.playerConditionSnapshot = snapshotPlayerConditions(player);
		}
		journal.persist();
		if (policy != PlayerStatePolicy.CHECKPOINT_VERIFY) {
			clearPlayer(player);
		}
		return journal;
	}

	private Path checkpointPath() {
		return path.resolveSibling("dev-client-regression-checkpoint.nbt");
	}

	private static CompoundTag snapshotPlayer(ServerPlayer player) {
		CompoundTag state = new CompoundTag();
		state.putUUID("player", player.getUUID());
		state.put("inventory", player.getInventory().save(new ListTag()));
		state.putInt("selected", player.getInventory().selected);
		state.putInt("gameMode", player.gameMode.getGameModeForPlayer().getId());
		state.put("carried", saveOptionalStack(player.containerMenu.getCarried()));
		ListTag crafting = new ListTag();
		for (int slot = 1; slot <= 4; slot++) {
			crafting.add(saveOptionalStack(player.inventoryMenu.getSlot(slot).getItem()));
		}
		state.put("crafting", crafting);
		return state;
	}

	private static CompoundTag saveOptionalStack(ItemStack stack) {
		return stack.isEmpty() ? new CompoundTag() : stack.save(new CompoundTag());
	}

	private static CompoundTag snapshotPlayerConditions(ServerPlayer player) {
		CompoundTag snapshot = new CompoundTag();
		snapshot.putFloat("health", player.getHealth());
		ListTag effects = new ListTag();
		for (MobEffectInstance effect : player.getActiveEffects()) {
			effects.add(effect.save(new CompoundTag()));
		}
		snapshot.put("effects", effects);
		return snapshot;
	}

	private static void restorePlayerConditions(ServerPlayer player, CompoundTag snapshot) {
		if (snapshot == null) {
			return;
		}
		player.removeAllEffects();
		ListTag effects = snapshot.getList("effects", 10);
		for (int index = 0; index < effects.size(); index++) {
			MobEffectInstance effect = MobEffectInstance.load(effects.getCompound(index));
			if (effect == null) {
				throw new IllegalStateException("Could not restore saved player effect " + effects.getCompound(index));
			}
			player.addEffect(effect);
		}
		player.setHealth(snapshot.getFloat("health"));
	}

	private static CompoundTag normalizeEmptyStackSnapshots(CompoundTag snapshot) {
		// Legacy save() can encode empty air with different counts across a reload.
		// Match saveOptional() without altering real-item NBT or provenance fields.
		CompoundTag normalized = snapshot.copy();
		if (ItemStack.of(snapshot.getCompound("carried")).isEmpty()) {
			normalized.put("carried", new CompoundTag());
		}
		ListTag crafting = snapshot.getList("crafting", 10).copy();
		for (int slot = 0; slot < crafting.size(); slot++) {
			if (ItemStack.of(crafting.getCompound(slot)).isEmpty()) {
				crafting.set(slot, new CompoundTag());
			}
		}
		normalized.put("crafting", crafting);
		return normalized;
	}

	private static void clearPlayer(ServerPlayer player) {
		player.containerMenu.setCarried(ItemStack.EMPTY);
		for (int slot = 1; slot <= 4; slot++) {
			player.inventoryMenu.getSlot(slot).set(ItemStack.EMPTY);
		}
		player.closeContainer();
		player.getInventory().clearContent();
		player.getInventory().selected = 0;
		player.connection.send(new ClientboundSetCarriedItemPacket(0));
		player.inventoryMenu.sendAllDataToRemote();
	}

	private static void restorePlayer(ServerPlayer player, CompoundTag snapshot) {
		if (snapshot == null) {
			return;
		}
		snapshot = normalizeEmptyStackSnapshots(snapshot);
		if (!snapshot.getUUID("player").equals(player.getUUID())) {
			throw new IllegalStateException("Recovery journal belongs to another player");
		}
		clearPlayer(player);
		player.getInventory().load(snapshot.getList("inventory", 10));
		player.getInventory().selected = snapshot.getInt("selected");
		player.setGameMode(GameType.byId(snapshot.getInt("gameMode")));
		player.connection.send(new ClientboundSetCarriedItemPacket(player.getInventory().selected));
		ListTag crafting = snapshot.getList("crafting", 10);
		for (int slot = 1; slot <= 4; slot++) {
			player.inventoryMenu.getSlot(slot).set(ItemStack.of(crafting.getCompound(slot - 1)));
		}
		player.inventoryMenu.setCarried(ItemStack.of(snapshot.getCompound("carried")));
		player.inventoryMenu.sendAllDataToRemote();
		if (!snapshotPlayer(player).equals(snapshot)) {
			throw new IllegalStateException("Restored player inventory/cursor/crafting/selection/gamemode differs from journal");
		}
	}

	public void finish(ServerPlayer player, BlockPos support, boolean successful) {
		if (playerState == PlayerStatePolicy.CHECKPOINT_VERIFY) {
			if (successful && !committingVerification) {
				committingVerification = true;
				persist();
			}
			if (!committingVerification) {
				restore(player, support, preparedPlayer, false);
				restorePlayerConditions(player, playerConditionSnapshot);
				clearJournal();
				return;
			}
		}
		boolean retain = successful && playerState == PlayerStatePolicy.CHECKPOINT_PREPARE;
		CompoundTag prepared = retain ? snapshotPlayer(player) : null;
		restore(player, support, retain ? null : playerSnapshot, retain ? null : playerConditionSnapshot, false);
		if (retain) {
			CompoundTag checkpoint = new CompoundTag();
			checkpoint.putString("checkpoint", checkpointId);
			checkpoint.putString("world", path.getParent().toAbsolutePath().toString());
			checkpoint.putUUID("player", player.getUUID());
			checkpoint.putUUID("boot", SERVER_BOOTS.get(player.getServer()));
			checkpoint.putUUID("token", UUID.randomUUID());
			diagnostics.put("restartPreparationToken", checkpoint.getUUID("token").toString());
			diagnostics.put("restartPreparationBootId", checkpoint.getUUID("boot").toString());
			checkpoint.put("originalPlayer", playerSnapshot);
			checkpoint.put("originalPlayerConditions", playerConditionSnapshot);
			checkpoint.put("preparedPlayer", prepared);
			writeTag(checkpointPath(), checkpoint);
		} else if (playerState != PlayerStatePolicy.ISOLATED) {
			try {
				Files.deleteIfExists(checkpointPath());
			} catch (IOException e) {
				throw new IllegalStateException("Could not consume restart checkpoint", e);
			}
		}
		clearJournal();
	}

	public void recordBlock(ServerLevel level, BlockPos pos) {
		String key = level.dimension().location() + ":" + pos.asLong();
		if (blocks.containsKey(key)) {
			return;
		}
		CompoundTag entry = new CompoundTag();
		entry.putString("dimension", level.dimension().location().toString());
		entry.putLong("position", pos.asLong());
		entry.put("state", NbtUtils.writeBlockState(level.getBlockState(pos)));
		BlockEntity blockEntity = level.getBlockEntity(pos);
		if (blockEntity != null) {
			entry.put("blockEntity", blockEntity.saveWithFullMetadata());
		}
		blocks.put(key, entry);
		try {
			persist();
		} catch (RuntimeException e) {
			blocks.remove(key);
			throw e;
		}
	}

	public void recordCreatedEntity(Entity entity) {
		recordEntity(entity, null);
	}

	public UUID createStorageIdentity() {
		UUID id = UUID.randomUUID();
		createdStorageIds.add(id);
		try {
			persist();
		} catch (RuntimeException e) {
			createdStorageIds.remove(id);
			throw e;
		}
		return id;
	}

	public void recordPendingStorageSpawn(ServerLevel level, ResourceLocation type, UUID storageId) {
		if (!createdStorageIds.contains(storageId))
			throw new IllegalStateException("Placement input is not owned by this fixture: " + storageId);
		CompoundTag entry = new CompoundTag();
		entry.putString("dimension", level.dimension().location().toString());
		entry.putString("type", type.toString());
		entry.putUUID("storageId", storageId);
		pendingStorageSpawns.put(storageId, entry);
		persist();
	}

	public void completeStorageSpawn(UUID storageId) {
		pendingStorageSpawns.remove(storageId);
		persist();
	}

	public void recordNewItemDrops(ServerLevel level, AABB bounds, Set<UUID> existingItemEntityIds) {
		level.getEntitiesOfClass(ItemEntity.class, bounds, entity -> !existingItemEntityIds.contains(entity.getUUID())).forEach(this::recordCreatedEntity);
	}

	public void setStorageDropPacked(boolean enabled) {
		if (storageDropPacked == null) {
			storageDropPacked = Config.COMMON.dropPacked.get();
		}
		Config.COMMON.dropPacked.set(enabled);
	}

	public void recordCreatedTankGroup(ServerLevel level, TankBlockEntity tank) {
		LinkedStorageEndpointData endpoint = tank.getLinkedStorageEndpointData();
		CompoundTag original = blocks.get(level.dimension().location() + ":" + tank.getBlockPos().asLong());
		if (endpoint == null || original == null || original.getCompound("blockEntity").contains("linkedStorageEndpoint")
				|| createdTankGroups.containsKey(endpoint.groupId())
				|| !LinkedStorageGroupsSavedData.get(level).manager().isPrimaryEndpoint(endpoint.groupId(), endpoint.endpointId())) {
			return;
		}
		CompoundTag group = new CompoundTag();
		group.putString("dimension", level.dimension().location().toString());
		group.putUUID("group", endpoint.groupId());
		group.putUUID("primary", endpoint.endpointId());
		createdTankGroups.put(endpoint.groupId(), group);
		try {
			persist();
		} catch (RuntimeException e) {
			createdTankGroups.remove(endpoint.groupId());
			throw e;
		}
	}
	public void recordDeathRespawnRules(ServerLevel level) {
		String key = level.dimension().location().toString();
		CompoundTag previous = gameRules.get(key);
		if (previous != null && previous.contains("keepInventory", Tag.TAG_BYTE)) {
			return;
		}
		CompoundTag entry = previous == null ? new CompoundTag() : previous.copy();
		entry.putString("dimension", key);
		entry.putBoolean("keepInventory", level.getGameRules().getBoolean(GameRules.RULE_KEEPINVENTORY));
		entry.putBoolean("immediateRespawn", level.getGameRules().getBoolean(GameRules.RULE_DO_IMMEDIATE_RESPAWN));
		persistWorldSettings(key, previous, entry);
	}

	public void recordDayTime(ServerLevel level) {
		String key = level.dimension().location().toString();
		CompoundTag previous = gameRules.get(key);
		if (previous != null && previous.contains("dayTime", Tag.TAG_LONG)) {
			return;
		}
		CompoundTag entry = previous == null ? new CompoundTag() : previous.copy();
		entry.putString("dimension", key);
		entry.putLong("dayTime", level.getDayTime());
		persistWorldSettings(key, previous, entry);
	}

	private void persistWorldSettings(String key, CompoundTag previous, CompoundTag entry) {
		gameRules.put(key, entry);
		try {
			persist();
		} catch (RuntimeException e) {
			if (previous == null) {
				gameRules.remove(key);
			} else {
				gameRules.put(key, previous);
			}
			throw e;
		}
	}

	public void recordExistingEntity(Entity entity) {
		CompoundTag snapshot = new CompoundTag();
		if (!entity.save(snapshot)) {
			throw new IllegalStateException("Cannot snapshot entity " + entity.getUUID());
		}
		recordEntity(entity, snapshot);
	}

	private void recordEntity(Entity entity, CompoundTag snapshot) {
		String key = entity.level().dimension().location() + ":" + entity.getUUID();
		if (entities.containsKey(key)) {
			return;
		}
		CompoundTag entry = new CompoundTag();
		entry.putString("dimension", entity.level().dimension().location().toString());
		entry.putUUID("uuid", entity.getUUID());
		if (snapshot != null) {
			entry.put("original", snapshot);
		}
		entities.put(key, entry);
		try {
			persist();
		} catch (RuntimeException e) {
			entities.remove(key);
			throw e;
		}
	}

	public void restore(ServerPlayer player, BlockPos support) {
		restore(player, support, playerSnapshot, playerConditionSnapshot, true);
	}

	private void restore(ServerPlayer player, BlockPos support, CompoundTag playerSnapshot, boolean clearJournal) {
		restore(player, support, playerSnapshot, null, clearJournal);
	}

	private void restore(ServerPlayer player, BlockPos support, CompoundTag playerSnapshot, CompoundTag playerConditions, boolean clearJournal) {
		restoreExternalResources(player);
		List<String> failures = new ArrayList<>();
		if (storageDropPacked != null) {
			Config.COMMON.dropPacked.set(storageDropPacked);
			storageDropPacked = null;
		}
		for (CompoundTag entry : gameRules.values()) {
			try {
				ServerLevel level = level(player, entry);
				if (entry.contains("keepInventory", Tag.TAG_BYTE)) {
					level.getGameRules().getRule(GameRules.RULE_KEEPINVENTORY).set(entry.getBoolean("keepInventory"), level.getServer());
				}
				if (entry.contains("immediateRespawn", 1)) {
					level.getGameRules().getRule(GameRules.RULE_DO_IMMEDIATE_RESPAWN).set(entry.getBoolean("immediateRespawn"), level.getServer());
				}
				if (entry.contains("dayTime", Tag.TAG_LONG)) {
					level.setDayTime(entry.getLong("dayTime"));
				}
			} catch (RuntimeException e) {
				failures.add("game rule " + entry.getString("dimension") + ": " + e.getMessage());
			}
		}
		restoreEntities(player, failures);
		List<CompoundTag> blockEntries = new ArrayList<>(blocks.values());
		for (CompoundTag entry : blockEntries) {
			ServerLevel level = level(player, entry);
			if (level.getBlockEntity(BlockPos.of(entry.getLong("position"))) instanceof TankBlockEntity tank) {
				recordCreatedTankGroup(level, tank);
				tank.suppressTransactionalRemoval();
			}
		}
		for (int i = blockEntries.size() - 1; i >= 0; i--) {
			CompoundTag entry = blockEntries.get(i);
			try {
				ServerLevel level = level(player, entry);
				BlockPos pos = BlockPos.of(entry.getLong("position"));
				CompoundTag originalState = entry.getCompound("state");
				if (!originalState.contains("Name", 8) || !BuiltInRegistries.BLOCK.containsKey(new ResourceLocation(originalState.getString("Name")))) {
					throw new IllegalStateException("Original block is unavailable at " + pos + ": " + originalState.getString("Name"));
				}
				BlockState state = NbtUtils.readBlockState(level.registryAccess().lookupOrThrow(Registries.BLOCK), originalState);
				AABB nearby = new AABB(pos).inflate(3);
				Set<UUID> previousDrops = level.getEntitiesOfClass(ItemEntity.class, nearby).stream().map(Entity::getUUID).collect(Collectors.toSet());
				level.setBlockAndUpdate(pos, state);
				level.getEntitiesOfClass(ItemEntity.class, nearby).stream().filter(entity -> !previousDrops.contains(entity.getUUID()))
						.forEach(Entity::discard);
				if (entry.contains("blockEntity", 10)) {
					BlockEntity blockEntity = BlockEntity.loadStatic(pos, state, entry.getCompound("blockEntity"));
					if (blockEntity == null) {
						throw new IllegalStateException("Could not restore block entity at " + pos);
					}
					level.setBlockEntity(blockEntity);
					level.sendBlockUpdated(pos, state, state, 3);
				}
			} catch (RuntimeException e) {
				failures.add("block " + BlockPos.of(entry.getLong("position")) + ": " + e.getMessage());
			}
		}
		if (support != null) {
			for (int x = -4; x <= 4; x++) {
				for (int z = -4; z <= 4; z++) {
					BlockPos pos = support.offset(x, 0, z);
					if (!player.serverLevel().getBlockState(pos).is(Blocks.STONE)) {
						failures.add("protected support missing at " + pos);
					}
				}
			}
		}
		if (playerSnapshot != null) {
			try {
				restorePlayer(player, playerSnapshot);
				restorePlayerConditions(player, playerConditions);
			} catch (RuntimeException e) {
				failures.add("player: " + e.getMessage());
			}
		}
		if (!failures.isEmpty()) {
			throw new IllegalStateException("Cleanup of " + runId + " failed: " + String.join("; ", failures));
		}
		for (CompoundTag group : createdTankGroups.values()) {
			LinkedStorageGroupsSavedData.get(level(player, group)).manager().discardUnboundGroup(group.getUUID("group"), group.getUUID("primary"));
		}
		if (clearJournal) {
			clearJournal();
		}
	}

	private void restoreExternalResources(ServerPlayer player) {
		for (UUID id : new ArrayList<>(externalResources.keySet())) {
			CompoundTag envelope = externalResources.get(id);
			ResourceLocation type = new ResourceLocation(envelope.getString("type"));
			ExternalResourceCleaner cleaner = EXTERNAL_RESOURCE_CLEANERS.get(type);
			if (cleaner == null) {
				throw new IllegalStateException("No external resource cleaner registered for " + type);
			}
			cleaner.clean(player, envelope.getCompound("state").copy(), state -> updateExternalResource(id, state));
			externalResources.remove(id);
			try {
				persist();
			} catch (RuntimeException e) {
				externalResources.put(id, envelope);
				throw e;
			}
		}
	}

	private void restoreEntities(ServerPlayer player, List<String> failures) {
		for (CompoundTag spawn : new ArrayList<>(pendingStorageSpawns.values())) {
			try {
				UUID storageId = spawn.getUUID("storageId");
				if (!createdStorageIds.contains(storageId))
					throw new IllegalStateException("Unproven delayed storage spawn: " + storageId);
				ServerLevel level = level(player, spawn);
				for (Entity entity : level.getAllEntities()) {
					if (BuiltInRegistries.ENTITY_TYPE.getKey(entity.getType()).toString().equals(spawn.getString("type"))
							&& entity instanceof IMovingStorageEntity moving
							&& storageId.equals(NBTHelper.getUniqueId(moving.getStorageItem(), StorageWrapper.UUID_TAG).orElse(null)))
						recordCreatedEntity(entity);
				}
				completeStorageSpawn(storageId);
			} catch (RuntimeException e) {
				failures.add("delayed entity creation: " + e.getMessage());
			}
		}
		List<CompoundTag> entityEntries = new ArrayList<>(entities.values());
		for (int i = entityEntries.size() - 1; i >= 0; i--) {
			CompoundTag entry = entityEntries.get(i);
			try {
				ServerLevel level = level(player, entry);
				UUID id = entry.getUUID("uuid");
				Entity current = level.getEntity(id);
				if (current != null) {
					current.discard();
				}
				if (entry.contains("original", 10)) {
					Entity original = EntityType.loadEntityRecursive(entry.getCompound("original"), level, entity -> entity);
					if (original == null || !level.addFreshEntity(original)) {
						throw new IllegalStateException("Could not restore entity " + id);
					}
				}
			} catch (RuntimeException e) {
				failures.add("entity " + entry.getUUID("uuid") + ": " + e.getMessage());
			}
		}
	}

	private void clearJournal() {
		try {
			Files.deleteIfExists(path);
		} catch (IOException e) {
			throw new IllegalStateException("Could not clear recovery journal " + path, e);
		}
	}

	private static ServerLevel level(ServerPlayer player, CompoundTag entry) {
		ResourceKey<Level> dimension = ResourceKey.create(Registries.DIMENSION, new ResourceLocation(entry.getString("dimension")));
		ServerLevel level = player.getServer().getLevel(dimension);
		if (level == null) {
			throw new IllegalStateException("Dimension is unavailable: " + dimension.location());
		}
		return level;
	}

	private static RegressionMutationJournal read(Path path) {
		try {
			CompoundTag root = NbtIo.readCompressed(path.toFile());
			RegressionMutationJournal journal = new RegressionMutationJournal(path, root.getString("runId"));
			journal.playerState = root.contains("playerState", 8) ? PlayerStatePolicy.parse(root.getString("playerState")) : PlayerStatePolicy.ISOLATED;
			journal.checkpointId = root.getString("checkpoint");
			journal.committingVerification = root.getBoolean("committingVerification");
			if (root.contains("preparedPlayer", 10)) {
				journal.preparedPlayer = root.getCompound("preparedPlayer");
			}
			if (root.contains("playerSnapshot", 10)) {
				journal.playerSnapshot = root.getCompound("playerSnapshot");
			}
			if (root.contains("playerConditionSnapshot", 10)) {
				journal.playerConditionSnapshot = root.getCompound("playerConditionSnapshot");
			}
			ListTag gameRuleList = root.getList("gameRules", 10);
			for (int i = 0; i < gameRuleList.size(); i++) {
				CompoundTag entry = gameRuleList.getCompound(i);
				journal.gameRules.put(entry.getString("dimension"), entry);
			}
			ListTag blockList = root.getList("blocks", 10);
			for (int i = 0; i < blockList.size(); i++) {
				CompoundTag entry = blockList.getCompound(i);
				journal.blocks.put(entry.getString("dimension") + ":" + entry.getLong("position"), entry);
			}
			ListTag entityList = root.getList("entities", 10);
			ListTag storageIds = root.getList("createdStorageIds", 10);
			for (int i = 0; i < storageIds.size(); i++) {
				journal.createdStorageIds.add(storageIds.getCompound(i).getUUID("storageId"));
			}
			ListTag pendingSpawns = root.getList("pendingStorageSpawns", 10);
			for (int i = 0; i < pendingSpawns.size(); i++) {
				CompoundTag entry = pendingSpawns.getCompound(i);
				journal.pendingStorageSpawns.put(entry.getUUID("storageId"), entry);
			}
			for (int i = 0; i < entityList.size(); i++) {
				CompoundTag entry = entityList.getCompound(i);
				journal.entities.put(entry.getString("dimension") + ":" + entry.getUUID("uuid"), entry);
			}
			ListTag groups = root.getList("createdTankGroups", 10);
			for (int i = 0; i < groups.size(); i++) {
				CompoundTag group = groups.getCompound(i);
				journal.createdTankGroups.put(group.getUUID("group"), group);
			}
			ListTag external = root.getList(EXTERNAL_RESOURCES_TAG, 10);
			for (int i = 0; i < external.size(); i++) {
				CompoundTag envelope = external.getCompound(i);
				journal.externalResources.put(envelope.getUUID("id"), envelope);
			}
			return journal;
		} catch (IOException e) {
			throw new IllegalStateException("Could not read recovery journal " + path, e);
		}
	}

	private void persist() {
		CompoundTag root = new CompoundTag();
		root.putString("runId", runId);
		root.putString("playerState", playerState.serializedName());
		root.putString("checkpoint", checkpointId);
		root.putBoolean("committingVerification", committingVerification);
		if (preparedPlayer != null) {
			root.put("preparedPlayer", preparedPlayer);
		}
		if (playerSnapshot != null) {
			root.put("playerSnapshot", playerSnapshot);
		}
		if (playerConditionSnapshot != null) {
			root.put("playerConditionSnapshot", playerConditionSnapshot);
		}
		ListTag gameRuleList = new ListTag();
		gameRules.values().forEach(gameRuleList::add);
		root.put("gameRules", gameRuleList);
		ListTag blockList = new ListTag();
		blocks.values().forEach(blockList::add);
		root.put("blocks", blockList);
		ListTag entityList = new ListTag();
		entities.values().forEach(entityList::add);
		root.put("entities", entityList);
		ListTag storageIds = new ListTag();
		for (UUID id : createdStorageIds) {
			CompoundTag entry = new CompoundTag();
			entry.putUUID("storageId", id);
			storageIds.add(entry);
		}
		root.put("createdStorageIds", storageIds);
		ListTag pendingSpawns = new ListTag();
		pendingStorageSpawns.values().forEach(pendingSpawns::add);
		root.put("pendingStorageSpawns", pendingSpawns);
		ListTag groups = new ListTag();
		createdTankGroups.values().forEach(groups::add);
		root.put("createdTankGroups", groups);
		ListTag external = new ListTag();
		externalResources.values().forEach(external::add);
		root.put(EXTERNAL_RESOURCES_TAG, external);
		writeTag(path, root);
	}

	private static CompoundTag readTag(Path path) {
		try {
			return NbtIo.readCompressed(path.toFile());
		} catch (IOException e) {
			throw new IllegalStateException("Could not read restart checkpoint " + path, e);
		}
	}

	private static void writeTag(Path path, CompoundTag root) {
		Path temp = path.resolveSibling(path.getFileName() + ".tmp");
		try {
			NbtIo.writeCompressed(root, temp.toFile());
			try {
				Files.move(temp, path, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
			} catch (AtomicMoveNotSupportedException e) {
				throw new IOException("Recovery journal requires an atomic filesystem move", e);
			}
		} catch (IOException e) {
			throw new IllegalStateException("Could not persist recovery journal " + path, e);
		}
	}
}
