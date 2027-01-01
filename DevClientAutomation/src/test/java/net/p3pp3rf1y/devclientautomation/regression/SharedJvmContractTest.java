package net.p3pp3rf1y.devclientautomation.regression;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.p3pp3rf1y.devclientautomation.regression.actions.LazyOptionalRegressionAction;
import net.p3pp3rf1y.devclientautomation.regression.actions.RegressionAction;
import net.p3pp3rf1y.devclientautomation.regression.actions.RegressionActionInvocation;
import net.p3pp3rf1y.devclientautomation.regression.actions.RegressionActionMetadata;
import org.junit.jupiter.api.Test;

import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SharedJvmContractTest {
	private static final String CANONICAL_ACTION_METADATA = """
			assert.backpackAutomationExtractable|1|minecraft:client,sophisticatedbackpacks
			assert.backpackPickupConfiguration|1|minecraft:client,sophisticatedbackpacks
			assert.canonicalBackpackTemplate|1|minecraft:client,sophisticatedbackpacks
			assert.canonicalCapturedMobs|1|minecraft:client,sophisticatedbackpacks
			assert.chatCompletion|1|minecraft:client
			assert.controllerLinkGroups|1|minecraft:client,sophisticatedstorage
			assert.controllerLinkLine|1|minecraft:client,sophisticatedstorage
			assert.controllerSharedGroup|2|minecraft:client,sophisticatedstorage
			assert.craftingTweakButtons|1|craftingtweaks,minecraft:client,sophisticatedcore
			assert.createCarriageDepot|1|create,minecraft:client
			assert.createMountedLinkedStorage|1|minecraft:client,sophisticatedstoragecreateintegration
			assert.createTank|1|minecraft:client,sophisticatedstoragecreateintegration
			assert.createTankPartition|1|minecraft:client,sophisticatedstoragecreateintegration
			assert.doubleChest|3|minecraft:client,sophisticatedstorage
			assert.heldBackpackContents|1|minecraft:client,sophisticatedbackpacks
			assert.heldBackpackFilter|1|minecraft:client,sophisticatedbackpacks
			assert.heldBackpackJukeboxPlayback|2|minecraft:client,sophisticatedbackpacks
			assert.inventoryCount|2|minecraft:client,sophisticatedbackpacks,sophisticatedstorage
			assert.inventoryInteractionCount|3|minecraft:client
			assert.inventoryInteractionLayout|1|minecraft:client,sophisticatedinventoryinteractions
			assert.linkedBackpackHost|1|minecraft:client,sophisticatedbackpacks
			assert.linkedBackpackTierUpgradeDelivery|1|minecraft:client,sophisticatedbackpacks
			assert.linkedBackpackTierUpgradeResult|1|minecraft:client,sophisticatedbackpacks
			assert.linkedItemContents|1|minecraft:client,sophisticatedcore
			assert.linkedJukeboxPlayback|1|minecraft:client,sophisticatedstorageinmotion
			assert.linkedMenuDelta|1|minecraft:client
			assert.linkedMenuSettings|1|minecraft:client,sophisticatedstorageinmotion
			assert.linkedSettings|1|minecraft:client,sophisticatedbackpacks,sophisticatedcore
			assert.linkedStorageBlock|1|minecraft:client,sophisticatedstorage
			assert.menu|2|minecraft:client
			assert.menuUpgradeLayout|1|minecraft:client,sophisticatedcore
			assert.movingForgedRejected|2|minecraft:client,sophisticatedstorageinmotion
			assert.movingLinked|1|minecraft:client,sophisticatedstorageinmotion
			assert.movingMenuPresentation|1|minecraft:client,sophisticatedstorageinmotion
			assert.movingNestedLinkedIdentity|1|minecraft:client,sophisticatedstorageinmotion
			assert.movingPresentation|1|minecraft:client,sophisticatedstorageinmotion
			assert.movingStorageCompatibilityProfile|1|minecraft:client,sophisticatedstorageinmotion
			assert.movingStorageTierUpgradeRecipe|2|minecraft:client,sophisticatedstorage,sophisticatedstorageinmotion
			assert.movingTank|1|minecraft:client,sophisticatedstorageinmotion
			assert.movingUnlinked|1|minecraft:client,sophisticatedstorageinmotion
			assert.packedDoubleChestDrop|1|minecraft:client,sophisticatedstorage
			assert.placedBackpackContents|1|minecraft:client,sophisticatedbackpacks
			assert.playerHealth|1|minecraft:client
			assert.playerInventoryBaseline|1|minecraft:client
			assert.restockBackpack|1|minecraft:client,sophisticatedbackpacks
			assert.restockBarrel|1|minecraft:client,sophisticatedstorage
			assert.sableTank|1|devclientautomation:disposableRuntime,minecraft:client,sable
			assert.settingsSelection|2|minecraft:client,sophisticatedcore
			assert.shulkerPreviewState|1|minecraft:client,sophisticatedstorage
			assert.sleepingBagDeployment|6|minecraft:client,sophisticatedbackpacks
			assert.sortMode|1|minecraft:client,sophisticatedcore
			assert.storage.compression|1|minecraft:client,sophisticatedstorage
			assert.storageResources|1|minecraft:client,sophisticatedstorage,sophisticatedstorageinmotion
			assert.storageTierUpgradeRecipe|2|minecraft:client,sophisticatedstorage
			assert.tank|2|minecraft:client,sophisticatedstorage
			assert.tankCrafting|1|minecraft:client,sophisticatedstorageinmotion
			assert.tankMenu|2|minecraft:client,sophisticatedstorage
			assert.upgradeSlot|2|minecraft:client,sophisticatedcore
			assert.vanillaMenuSlot|1|minecraft:client
			await.backpackBlock|1|minecraft:client,sophisticatedbackpacks
			await.itemEntity|1|minecraft:client
			await.menu|2|minecraft:client
			await.menuClosed|1|minecraft:client
			await.playerCraftingResult|1|minecraft:client
			await.storageBlock|1|minecraft:client,sophisticatedstorage
			await.vanillaMenu|3|minecraft:client
			backpack.breakAndAssertDrop|1|minecraft:client,sophisticatedbackpacks
			backpack.configureDeposit|1|minecraft:client,sophisticatedbackpacks
			backpack.configureFilter|1|minecraft:client,sophisticatedbackpacks
			backpack.configurePickup|1|minecraft:client,sophisticatedbackpacks
			backpack.configureRestock|1|minecraft:client,sophisticatedbackpacks
			backpack.createInMainHand|1|minecraft:client,sophisticatedbackpacks
			backpack.fillStorage|1|minecraft:client,sophisticatedbackpacks
			backpack.linkHeld|1|minecraft:client,sophisticatedbackpacks
			backpack.pickupPlaced|1|minecraft:client,sophisticatedbackpacks
			backpack.placeHeld|2|minecraft:client,sophisticatedbackpacks
			backpack.probeFilterIO|1|minecraft:client,sophisticatedbackpacks
			backpack.setStorageSlot|1|minecraft:client,sophisticatedbackpacks
			backpack.templateCommand|1|minecraft:client,sophisticatedbackpacks
			backpack.useOnStorage|2|minecraft:client,sophisticatedbackpacks,sophisticatedstorage
			capability.mountedTankFluid|1|minecraft:client,sophisticatedstoragecreateintegration
			capability.storageResourceCache|1|minecraft:client,sophisticatedstorage
			capability.tankFluid|2|minecraft:client,sophisticatedstorage
			capability.transferLinkedBackpackFluid|1|minecraft:client,sophisticatedbackpacks
			capability.transferLinkedPumpFluid|1|minecraft:client,sophisticatedbackpacks
			capability.transferStorageResource|1|minecraft:client,sophisticatedstorage,sophisticatedstorageinmotion
			create.assembleTank|1|minecraft:client,sophisticatedstoragecreateintegration
			create.assembleTrain|1|create,minecraft:client
			create.bindTrainTank|1|minecraft:client,sophisticatedstoragecreateintegration
			create.disassembleBackpack|1|minecraft:client,sophisticatedbackpackscreateintegration
			create.disassembleTank|1|minecraft:client,sophisticatedstoragecreateintegration
			create.rotateTank|1|minecraft:client,sophisticatedstoragecreateintegration
			diagnostic.screenshot|1|minecraft:client
			exercise.storage.compressionAutomation|1|minecraft:client,sophisticatedstorage
			exercise.storage.compressionFront|1|minecraft:client,sophisticatedstorage
			fixture.backpack.setHeldJukeboxDisc|2|minecraft:client,sophisticatedbackpacks
			fixture.backpack.setUpgrade|2|minecraft:client,sophisticatedbackpacks
			fixture.block.set|1|minecraft:client
			fixture.chunk.reloadBlockEntities|2|minecraft:client,sophisticatedstorage
			fixture.controller.reload|1|minecraft:client,sophisticatedstorage
			fixture.controller.scanAdjacent|1|minecraft:client
			fixture.controllerLinkGroups.breakBarrel|1|minecraft:client,sophisticatedstorage
			fixture.controllerLinkLine.breakFirstBarrel|1|minecraft:client,sophisticatedstorage
			fixture.create.connectTankInterface|1|minecraft:client,sophisticatedstoragecreateintegration
			fixture.create.mountBackpack|1|minecraft:client,sophisticatedbackpackscreateintegration
			fixture.create.mountLinkedStorage|1|minecraft:client,sophisticatedstoragecreateintegration
			fixture.create.mountTankCart|1|minecraft:client,sophisticatedstoragecreateintegration
			fixture.create.obstructTank|1|minecraft:client,sophisticatedstoragecreateintegration
			fixture.create.placeTrainDepot|1|create,minecraft:client
			fixture.create.placeTrainTank|1|minecraft:client,sophisticatedstoragecreateintegration
			fixture.create.setMountedBackpackSlot|1|minecraft:client,sophisticatedbackpackscreateintegration
			fixture.create.setMountedSlot|1|minecraft:client,sophisticatedstoragecreateintegration
			fixture.create.tankRig|1|minecraft:client,sophisticatedstoragecreateintegration
			fixture.create.trainRig|1|create,minecraft:client
			fixture.create.updateCarriageCargo|1|create,minecraft:client
			fixture.entity.spawnPig|1|minecraft:client
			fixture.inventoryInteractionSettings|1|minecraft:client,sophisticatedinventoryinteractions
			fixture.itemEntity.spawn|1|minecraft:client
			fixture.linked.replaceRoot|1|minecraft:client,sophisticatedcore
			fixture.moving.captureNestedLinkedCarrier|1|minecraft:client,sophisticatedstorageinmotion
			fixture.moving.holdRecoveredInner|1|minecraft:client,sophisticatedstorageinmotion
			fixture.moving.placement|1|minecraft:client,sophisticatedstorageinmotion
			fixture.moving.reload|1|minecraft:client,sophisticatedstorageinmotion
			fixture.moving.restoreDrop|1|minecraft:client,sophisticatedstorageinmotion
			fixture.moving.setJukeboxDisc|1|minecraft:client,sophisticatedstorageinmotion
			fixture.moving.spawn|1|minecraft:client,sophisticatedstorageinmotion
			fixture.openInventoryInteractionMenu|1|minecraft:client
			fixture.player.copyInventoryItem|1|minecraft:client
			fixture.player.setGameMode|1|minecraft:client
			fixture.region.reset|3|minecraft:client
			fixture.sleepingBag.reloadBlockEntities|1|minecraft:client,sophisticatedbackpacks
			fixture.storage.compression|1|minecraft:client,sophisticatedstorage
			fixture.storage.contentsFilter|1|minecraft:client,sophisticatedstorage
			fixture.storage.createLockTool|1|minecraft:client,sophisticatedstorage
			fixture.storage.dropPacked|1|minecraft:client,sophisticatedstorage
			fixture.storage.setUpgrade|1|minecraft:client,sophisticatedstorage
			fixture.tank.item|1|minecraft:client,sophisticatedstorage
			fixture.tank.recoverDrop|1|minecraft:client,sophisticatedstorage
			fixture.tank.reload|1|minecraft:client,sophisticatedstorage
			fixture.tank.spawnExperience|1|minecraft:client,sophisticatedstorage
			fixture.world.setDayTime|1|minecraft:client
			input.backpackKeybind|1|minecraft:client,sophisticatedbackpacks
			input.chatCommand|1|minecraft:client
			input.dragInventoryInteractionGroup|1|minecraft:client,sophisticatedinventoryinteractions
			input.inventoryInteractionKeybind|2|minecraft:client,sophisticatedinventoryinteractions
			input.inventoryInteractionLayoutControl|1|minecraft:client,sophisticatedinventoryinteractions
			menu.captureInventoryInteractionLayout|1|minecraft:client,sophisticatedinventoryinteractions
			menu.captureLinkedRevision|1|minecraft:client
			menu.clickCapturedMob|1|minecraft:client,sophisticatedbackpacks
			menu.clickCraftingTweakButton|1|craftingtweaks,minecraft:client,sophisticatedcore
			menu.clickPlayerInventorySlot|1|minecraft:client
			menu.clickPumpControl|1|minecraft:client,sophisticatedcore
			menu.clickSettingsControl|1|minecraft:client,sophisticatedcore
			menu.clickSleepingControl|1|minecraft:client,sophisticatedbackpacks
			menu.clickSlot|1|minecraft:client,sophisticatedbackpacks
			menu.clickSortControl|1|minecraft:client,sophisticatedcore
			menu.clickStorageSettings|1|minecraft:client,sophisticatedcore
			menu.clickStorageSlot|2|minecraft:client,sophisticatedcore
			menu.clickTankGauge|1|minecraft:client,sophisticatedstorage
			menu.clickUpgradeSlot|1|minecraft:client,sophisticatedcore
			menu.clickVanillaSlot|1|minecraft:client
			menu.close|1|minecraft:client
			menu.dragVanillaSlot|1|minecraft:client
			menu.heldBackpackJukeboxPlayback|1|minecraft:client,sophisticatedbackpacks
			menu.jukeboxPlayback|1|minecraft:client,sophisticatedstorageinmotion
			menu.openUpgradeTab|1|minecraft:client,sophisticatedcore
			menu.quickMoveBackpackStorageSlot|1|minecraft:client,sophisticatedbackpacks
			menu.quickMovePlayerInventorySlot|1|minecraft:client,sophisticatedbackpacks
			menu.setCraftingRefill|1|minecraft:client,sophisticatedcore
			menu.setUpgradeTab|1|minecraft:client,sophisticatedcore
			moving.destroy|1|minecraft:client,sophisticatedstorageinmotion
			moving.probePackedPrimary|1|minecraft:client,sophisticatedstorageinmotion
			moving.probePickup|1|minecraft:client,sophisticatedstorageinmotion
			moving.setPacked|1|minecraft:client,sophisticatedstorageinmotion
			moving.setPresentation|1|minecraft:client,sophisticatedstorageinmotion
			moving.setSlot|1|minecraft:client,sophisticatedstorageinmotion
			moving.setUpgrade|1|minecraft:client,sophisticatedstorageinmotion
			observe.heldBackpackJukeboxSound|1|minecraft:client,sophisticatedbackpacks
			peer.action|1|minecraft:client
			peer.connect|1|minecraft:client
			player.breakTargetBlock|2|minecraft:client
			player.clearMainHand|1|minecraft:client
			player.createMainHandItem|1|minecraft:client
			player.keepInventoryDeathRespawn|3|minecraft:client
			player.lethalDamage|1|minecraft:client
			player.openInventory|1|minecraft:client
			player.placeHeldBlock|2|minecraft:client
			player.placeMovingStorage|1|minecraft:client,sophisticatedstorageinmotion
			player.reset|1|minecraft:client
			player.selectHotbarSlot|1|minecraft:client
			player.sendCommand|1|minecraft:client
			player.setInventorySlot|2|minecraft:client
			player.sneakUseFixtureEntity|1|minecraft:client
			player.useControllerLinkTool|1|minecraft:client,sophisticatedstorage
			player.useHeldItem|1|minecraft:client
			player.useHeldItemOnTarget|2|minecraft:client
			player.useMountedTank|1|minecraft:client,sophisticatedstoragecreateintegration
			player.useMovingStorage|1|minecraft:client,sophisticatedstorageinmotion
			player.useSleepingBag|1|minecraft:client,sophisticatedbackpacks
			player.useTankSegment|1|minecraft:client,sophisticatedstorage
			player.useTargetBlock|1|minecraft:client
			player.useWaterBucketAtTarget|1|minecraft:client
			profile.storage.compression|1|minecraft:client,sophisticatedstorage
			recipeviewer.dropSettingsGhost|1|jei,minecraft:client
			recipeviewer.transferRecipe|1|jei,minecraft:client
			sable.assembleArea|1|devclientautomation:disposableRuntime,minecraft:client,sable
			sable.assembleConnected|1|devclientautomation:disposableRuntime,minecraft:client,sable
			screen.reinitialize|1|minecraft:client
			storage.linkBlock|1|minecraft:client,sophisticatedstorage
			storage.setBlockSlot|2|minecraft:client,sophisticatedstorage
			world.removeSleepingBagSupport|1|minecraft:client,sophisticatedbackpacks
			world.removeTargetBlock|1|minecraft:client,sophisticatedstorage
			world.reopen|1|minecraft:client
			""";
	private static final String CANONICAL_ACTION_ORDER = """
			input.chatCommand
			fixture.inventoryInteractionSettings
			assert.chatCompletion
			menu.captureInventoryInteractionLayout
			assert.inventoryInteractionLayout
			input.dragInventoryInteractionGroup
			input.inventoryInteractionLayoutControl
			assert.tank
			assert.movingTank
			assert.tankCrafting
			assert.tankMenu
			fixture.moving.placement
			player.placeMovingStorage
			fixture.tank.item
			sable.assembleArea
			sable.assembleConnected
			assert.sableTank
			world.reopen
			fixture.create.tankRig
			create.assembleTank
			fixture.create.mountTankCart
			fixture.create.trainRig
			fixture.create.placeTrainTank
			fixture.create.placeTrainDepot
			create.assembleTrain
			create.bindTrainTank
			create.rotateTank
			create.disassembleTank
			fixture.create.updateCarriageCargo
			assert.createCarriageDepot
			assert.createTank
			assert.createTankPartition
			fixture.storage.dropPacked
			player.useMountedTank
			capability.mountedTankFluid
			fixture.create.connectTankInterface
			fixture.create.obstructTank
			player.useTankSegment
			capability.tankFluid
			fixture.tank.recoverDrop
			world.removeTargetBlock
			fixture.tank.spawnExperience
			fixture.tank.reload
			diagnostic.screenshot
			menu.clickPumpControl
			menu.clickSleepingControl
			assert.sleepingBagDeployment
			fixture.world.setDayTime
			player.useSleepingBag
			fixture.sleepingBag.reloadBlockEntities
			world.removeSleepingBagSupport
			input.backpackKeybind
			menu.clickTankGauge
			menu.clickSortControl
			assert.sortMode
			menu.clickStorageSettings
			menu.clickSettingsControl
			recipeviewer.dropSettingsGhost
			assert.settingsSelection
			assert.linkedSettings
			fixture.entity.spawnPig
			player.sneakUseFixtureEntity
			assert.canonicalCapturedMobs
			menu.clickCapturedMob
			player.useHeldItemOnTarget
			capability.storageResourceCache
			fixture.linked.replaceRoot
			fixture.backpack.setUpgrade
			fixture.backpack.setHeldJukeboxDisc
			fixture.storage.setUpgrade
			capability.transferStorageResource
			capability.transferLinkedBackpackFluid
			capability.transferLinkedPumpFluid
			assert.storageResources
			assert.storageTierUpgradeRecipe
			assert.movingStorageTierUpgradeRecipe
			fixture.region.reset
			player.reset
			player.keepInventoryDeathRespawn
			player.lethalDamage
			assert.playerHealth
			assert.playerInventoryBaseline
			backpack.createInMainHand
			backpack.templateCommand
			player.createMainHandItem
			fixture.player.copyInventoryItem
			player.breakTargetBlock
			backpack.setStorageSlot
			backpack.linkHeld
			storage.linkBlock
			backpack.configureFilter
			backpack.probeFilterIO
			assert.heldBackpackFilter
			backpack.configureRestock
			backpack.configureDeposit
			backpack.useOnStorage
			assert.inventoryCount
			assert.inventoryInteractionCount
			backpack.configurePickup
			backpack.fillStorage
			fixture.itemEntity.spawn
			await.itemEntity
			assert.backpackPickupConfiguration
			assert.restockBackpack
			assert.restockBarrel
			player.setInventorySlot
			backpack.placeHeld
			assert.placedBackpackContents
			assert.backpackAutomationExtractable
			assert.heldBackpackContents
			backpack.pickupPlaced
			backpack.breakAndAssertDrop
			player.placeHeldBlock
			await.backpackBlock
			await.storageBlock
			fixture.storage.contentsFilter
			fixture.storage.compression
			assert.storage.compression
			profile.storage.compression
			exercise.storage.compressionAutomation
			exercise.storage.compressionFront
			fixture.block.set
			fixture.controller.scanAdjacent
			fixture.controllerLinkLine.breakFirstBarrel
			fixture.controllerLinkGroups.breakBarrel
			player.useControllerLinkTool
			assert.controllerLinkLine
			assert.controllerLinkGroups
			fixture.moving.spawn
			moving.destroy
			fixture.moving.restoreDrop
			fixture.moving.reload
			fixture.moving.holdRecoveredInner
			fixture.create.mountLinkedStorage
			fixture.create.mountBackpack
			create.disassembleBackpack
			fixture.create.setMountedBackpackSlot
			fixture.create.setMountedSlot
			moving.setSlot
			fixture.moving.setJukeboxDisc
			moving.setUpgrade
			moving.setPacked
			moving.setPresentation
			moving.probePickup
			moving.probePackedPrimary
			player.useMovingStorage
			assert.movingLinked
			assert.linkedStorageBlock
			assert.createMountedLinkedStorage
			menu.captureLinkedRevision
			assert.linkedMenuDelta
			assert.linkedMenuSettings
			menu.jukeboxPlayback
			observe.heldBackpackJukeboxSound
			menu.heldBackpackJukeboxPlayback
			assert.heldBackpackJukeboxPlayback
			assert.linkedJukeboxPlayback
			assert.movingPresentation
			assert.movingUnlinked
			assert.movingForgedRejected
			fixture.moving.captureNestedLinkedCarrier
			assert.movingNestedLinkedIdentity
			assert.movingStorageCompatibilityProfile
			storage.setBlockSlot
			player.clearMainHand
			player.useHeldItem
			player.useWaterBucketAtTarget
			player.useTargetBlock
			await.menu
			await.vanillaMenu
			fixture.openInventoryInteractionMenu
			input.inventoryInteractionKeybind
			assert.menu
			assert.menuUpgradeLayout
			assert.linkedBackpackHost
			assert.linkedBackpackTierUpgradeResult
			assert.linkedBackpackTierUpgradeDelivery
			assert.linkedItemContents
			assert.canonicalBackpackTemplate
			player.sendCommand
			assert.controllerSharedGroup
			fixture.controller.reload
			fixture.chunk.reloadBlockEntities
			await.playerCraftingResult
			assert.doubleChest
			assert.packedDoubleChestDrop
			fixture.storage.createLockTool
			player.openInventory
			fixture.player.setGameMode
			menu.clickPlayerInventorySlot
			menu.clickVanillaSlot
			menu.dragVanillaSlot
			assert.shulkerPreviewState
			assert.vanillaMenuSlot
			player.selectHotbarSlot
			menu.clickStorageSlot
			menu.clickUpgradeSlot
			menu.openUpgradeTab
			peer.connect
			peer.action
			menu.setUpgradeTab
			assert.craftingTweakButtons
			menu.clickCraftingTweakButton
			screen.reinitialize
			menu.setCraftingRefill
			assert.upgradeSlot
			assert.movingMenuPresentation
			menu.clickSlot
			menu.quickMovePlayerInventorySlot
			menu.quickMoveBackpackStorageSlot
			menu.close
			await.menuClosed
			recipeviewer.transferRecipe
			""";
	private static final Set<String> REVISION_TWO = Set.of("assert.tank", "assert.tankMenu", "menu.clickStorageSlot", "assert.inventoryCount",
			"assert.upgradeSlot", "input.inventoryInteractionKeybind", "assert.menu", "assert.settingsSelection", "assert.movingStorageTierUpgradeRecipe",
			"assert.storageTierUpgradeRecipe", "await.menu", "backpack.placeHeld", "backpack.useOnStorage", "fixture.chunk.reloadBlockEntities",
			"player.setInventorySlot", "player.breakTargetBlock", "storage.setBlockSlot", "assert.movingForgedRejected", "assert.controllerSharedGroup",
			"player.useHeldItemOnTarget", "fixture.backpack.setHeldJukeboxDisc", "fixture.backpack.setUpgrade", "assert.heldBackpackJukeboxPlayback",
			"capability.tankFluid", "player.placeHeldBlock");
	private static final String CANONICAL_SUITE_TESTS = """
			backpack-menu:vanilla-workstation-actions-execute-with-valid-fixture,vanilla-workstation-actions-reject-invalid-context,vanilla-workstation-actions-cleanup-closes-screen,vanilla-workstation-harness-cleanup-restores-baseline,held-backpack-tank-battery-swap-preserves-slot-layout,held-backpack-memory-tank-shrink-restore,backpack-actions-execute-with-valid-fixture,placed-backpack-opens-synchronized-menu,held-backpack-opens-synchronized-item-menu,placed-backpack-menu-click-and-quick-move-stay-synchronized,linked-held-backpack-opens-with-enchanted-book,linked-placed-backpack-opens-with-enchanted-book,linked-held-backpack-quick-move-stays-synchronized,linked-placed-backpack-quick-move-stays-synchronized,linked-held-backpack-menu-receives-slot-delta
			backpack-jukebox-death:held-backpack-jukebox-keep-inventory-death-stops-and-replays,advanced-held-backpack-jukebox-death-replays-immediately,advanced-jukebox-death-replays-after-expiry
			reliquary-resurrection:generic-kill-without-rescue-item-completes-death,generic-kill-preserves-angelheart-vial,generic-kill-preserves-phoenix-down,generic-kill-preserves-both-rescue-items,ordinary-fire-rescues-with-angelheart-vial,ordinary-wither-rescues-with-phoenix-down,ordinary-generic-rescues-with-angelheart-vial,ordinary-generic-prefers-angelheart-vial-before-phoenix-down,lethal-damage-rejects-creative-immunity,player-health-observes-server-and-client-state,player-health-reports-server-below-minimum
			backpack-crafting:shapeless-recipe-insertion-replacement-and-removal,shaped-recipe-completion-repeated-take-and-reopen,shift-craft-refills-grid-and-exhausts-storage,recipe-remainder-replaced-by-next-recipe,upgrade-slot-actions-reject-invalid-context-and-time-out,crafting-cleanup-restores-player-baseline
			backpack-crafting-multiplayer:placed-backpack-crafting-preview-refreshes-for-guest
			backpack-crafting-tweaks:crafting-menu-survives-reinitialize-reopen-and-disconnect,crafting-buttons-survive-toggle-reinitialize-and-reopen,crafting-tweaks-actions-live-contracts
			backpack-cooking:normal-smelting-wet-sponge-retains-water-bucket,auto-smelting-wet-sponge-retains-water-bucket-prepare,auto-smelting-wet-sponge-water-bucket-restart
			backpack-sleeping:placed-backpack-deploys-and-packs-sleeping-bag,key-setting-survives-deploy-and-pack,sleeping-bag-deployment-survives-block-entity-reload,sleep-eligibility-preserves-spawn-and-sleeping-bag,head-support-loss-packs-sleeping-bag,occupied-foot-support-loss-wakes-and-packs,backpack-removal-cleans-up-occupied-sleeping-bag,sneak-pickup-after-sleeping-bag-deployment-restores-chest-slot,empty-inventory-interaction-takes-priority-over-sleeping-bag
			backpack-filters:basic-filter-input-allow-diamond-block-redstone,advanced-filter-input-allow-diamond-block-redstone,basic-filter-output-block-redstone-allow-diamond,advanced-filter-output-block-redstone-allow-diamond
			backpack-restock:basic-restock-allow-diamond,advanced-restock-allow-diamond,basic-restock-block-redstone,advanced-restock-block-redstone,basic-restock-empty-barrel,advanced-restock-empty-barrel
			backpack-pickup:basic-pickup-allows-diamond,basic-pickup-blocks-redstone,basic-pickup-full-backpack-falls-back-to-player,advanced-pickup-allows-diamond,advanced-pickup-blocks-redstone,advanced-pickup-full-backpack-falls-back-to-player
			inventory-interactions-keybind:vanilla-transfer-to-storage-filtered,vanilla-transfer-to-storage-all,vanilla-transfer-to-player-filtered,vanilla-transfer-to-player-all,backpack-transfer-to-storage-filtered,backpack-transfer-to-storage-all,backpack-transfer-to-player-filtered,backpack-transfer-to-player-all,vanilla-container-sort,player-inventory-sort,crafting-player-inventory-sort,furnace-player-inventory-sort,backpack-storage-sort,closed-screen-keybind-rejected,stale-menu-handle-rejected,wrong-hover-region-rejected,vanilla-menu-await-times-out-cleanly
			inventory-interactions-layout:independent-visibility-and-legacy-rules,small-machine-transfers,drag-reset-cancel-and-reinit,close-save-and-absolute-command-offsets,native-player-group-and-shortcut-suppression,actual-class-autocomplete-recent-first,pending-adjustment-cancel,drag-outside-editor-rejected
			item-entity-action-conformance:exact-item-identity-survives-same-item-neighbor
			backpack-create-disassembly:cart-disassembly-preserves-iron-backpack-contents,cart-disassembly-preserves-iron-backpack-break-drop
			storage-menu:place-and-open-barrel-synchronized-menu,placed-linked-block-open-menu-receives-live-slot-delta
			storage-shulker-preview:fresh-netherite-shulker-preview-drag-does-not-allocate-storage,drag-vanilla-slot-action-executes-and-cleans-up,shulker-preview-observes-fresh-server-and-client-state,shulker-preview-state-action-rejects-wrong-item,drag-vanilla-slot-rejects-closed-screen,drag-vanilla-slot-cleanup-restores-baseline
			storage-tanks:storage-slot-double-click-collects-matching-stack,placed-overfilled-tank-double-click-keeps-stack-upgrade,drop-packed-column-break-replace,drop-packed-single-retains-ejectable-upgrade,drop-packed-single-only-when-upgrade-needs-packing,drop-packed-linked-secondary-column,native-fluid-action-conformance,top-extension-hard-limit-and-secondary-fluid,middle-break-conserves-visible-shares,lock-rules-through-secondary,stack-dependent-split-drops-whole-group,primary-break-transfers-required-stack-once,packed-secondary-routes-to-one-complete-drop,tier-upgrade-updates-complete-physical-group,controller-discovers-native-primary-once,controller-io-ports-route-fluids-with-directional-restrictions,secondary-opens-native-menu,tank-only-link-shares-primary-capacity,pump-ticks-native-fluid-without-item-rows,non-player-removal-preserves-whole-groups-and-safe-splits,packed-obstruction-and-complete-reconstruction,magnet-collects-xp-through-native-fluid,xp-pump-collects-player-experience,advanced-pump-hand-direction-through-menu,basic-pump-output-through-menu,controller-multiple-tanks-removal-and-reload,every-segment-every-capability-face,different-tier-columns-stay-independent,advanced-pump-world-input-through-menu,filled-top-placement-keeps-lower-upgrades,filled-top-placement-transfers-required-stack,top-placement-keeps-two-upgrade-owners-independent,luminous-fluid-updates-world-light-and-reloads,bottom-placement-joins-upper-fluid-and-upgrades,pump-menu-removal-and-reinsertion-stays-synchronized,gauge-click-transfers-buckets-and-custom-experience-bottles,container-input-output-results-process-stacks-and-quick-move
			storage-tanks-create:mounted-secondary-lock-is-endpoint-local,mounted-menu-closes-out-of-range,mounted-void-upgrade-respects-simulation,mounted-native-pump-ticks-once-for-the-column,linked-bottom-partial-split-clamps-shared-pool,linked-horizontal-split-keeps-only-original-bottom-endpoint,collision-disassembly-recovers-bottom-upgrades-and-containers,wood-tier-mounted-smoke,copper-tier-mounted-smoke,iron-tier-mounted-smoke,diamond-tier-mounted-smoke,netherite-tier-mounted-smoke,portable-fluid-interface-capability-simulation-and-transfer,mounted-container-ticking-and-disassembly-invalidates-menu,mounted-height-tier-cost-and-lock-survive-reopen,linked-mounted-primary-shares-with-placed-secondary-after-reopen,mounted-fluid-all-segment-menus-and-reopen,whole-height-one,whole-height-two,whole-height-three,whole-height-four,horizontal-x-positive,horizontal-x-negative,horizontal-z-positive,horizontal-z-negative,inverted-x-physical-bottom,inverted-z-physical-bottom,partial-mask-01,partial-mask-02,partial-mask-03,partial-mask-04,partial-mask-05,partial-mask-06,partial-mask-07,partial-mask-08,partial-mask-09,partial-mask-10,partial-mask-11,partial-mask-12,partial-mask-13,partial-mask-14,partial-mask-15,partial-mask-16,partial-mask-17,partial-mask-18,partial-mask-19,partial-mask-20,partial-mask-21,partial-mask-22,partial-mask-23,partial-mask-24,partial-mask-25,partial-mask-26,partial-mask-27,partial-mask-28,partial-mask-29,partial-mask-30,whole-five-column-real-bearing,partial-alternating-bottom-moves-overflow-lost,assembled-world-save-reopen,cart-column-renders-and-opens-after-reload,train-tank-and-depot-sync
			storage-tanks-sable:area-empty-unpacked-gold-control,connected-empty-unpacked-gold-control,area-two-high-gold-lava-preserves-fluid,connected-two-high-gold-lava-preserves-fluid,area-two-high-gold-full-lava-no-extra-drops,connected-two-high-gold-full-lava-no-extra-drops,area-three-high-gold-full-lava-no-extra-drops,connected-three-high-gold-full-lava-no-extra-drops
			storage-tanks-inmotion:moving-overfilled-tank-double-click-keeps-stack-upgrade,linked-locks-remain-endpoint-local,boat-menu-closes-out-of-range,boat-void-upgrade-respects-simulation,animal-native-pump-has-one-authoritative-store,bucket-fluid-and-lock-server-authority,wood-tier-moving-smoke,copper-tier-moving-smoke,iron-tier-moving-smoke,diamond-tier-moving-smoke,netherite-tier-moving-smoke,boat-four-container-slots-process-through-real-menu,boat-player-placement-consumes-one,minecart-player-placement-consumes-one,boat-dispenser-placement-consumes-one,minecart-dispenser-placement-consumes-one,height-two-prepared-player-items-rejected,height-three-prepared-player-items-rejected,height-four-prepared-player-items-rejected,height-five-prepared-player-items-rejected,height-two-prepared-dispenser-boat-rejected,height-three-prepared-dispenser-cart-rejected,height-four-prepared-dispenser-boat-rejected,height-five-prepared-dispenser-cart-rejected,linked-native-pool-primary-tier-and-recoverable-drop,boat-player-crafting-and-uncrafting-components,minecart-player-crafting-and-uncrafting-components,height-two-player-crafting-rejected,height-three-player-crafting-rejected,height-four-player-crafting-rejected,height-five-player-crafting-rejected,donkey-install-menu-save-drop,mule-install-menu-save-drop,llama-install-menu-save-drop,trader-llama-install-menu-save-drop,height-two-rejected-on-every-animal,height-three-rejected-on-every-animal,height-four-rejected-on-every-animal,height-five-rejected-on-every-animal,boat-native-fluid-menu-and-redeploy,minecart-mutation-real-world-reopen
			storage-compression:locked-limited-barrel-menu-compacts-and-tracks,bounded-hot-path-profile,fifty-storages-same-tick-profile
			storage-break-drop-limit:break-full-linked-barrel-preserves-shared-inventory,break-full-linked-chest-preserves-shared-inventory,break-full-linked-double-chest-main-preserves-shared-inventory,break-full-linked-double-chest-other-preserves-shared-inventory,break-full-ordinary-barrel-is-blocked,break-small-ordinary-barrel-succeeds
			storage-packed-chest-waterlogging:fill-and-drain-first-packed-half,fill-and-drain-other-packed-half
			vanilla-double-chest-upgrade:upgrade-main-controller-at-main,upgrade-main-controller-at-secondary,upgrade-secondary-controller-at-main,upgrade-secondary-controller-at-secondary,tier-upgrade-main-keeps-controller-deposits,tier-upgrade-secondary-keeps-controller-deposits
			moving-linked-storage:boat-link-through-entity-interaction,minecart-link-through-entity-interaction,primary-tier-migrates-once-secondary-rejected,recoverable-boat-destruction-reopens-same-group,recoverable-minecart-destruction-reopens-same-group,horse-attach-and-drop-preserves-linked-carrier,nonrecoverable-secondary-detaches-without-erasing-group,removed-primary-pauses-authority-but-secondary-remains-usable,carried-primary-pauses-authority-but-secondary-remains-usable,forged-endpoint-and-tooltip-request-denied,limited-barrel-moving-links-with-compatible-profile,only-active-primary-runs-canonical-pickup-upgrade,packed-primary-pauses-pickup-secondary-menu-stays-usable,recovered-moving-carrier-places-original-linked-block,create-cart-mount-opens-original-linked-group,limited-barrel-mount-opens-linked-group,secondary-minecart-sees-boat-canonical-contents,serialized-moving-entity-reloads-same-canonical-group,moving-endpoints-share-upgrade-settings-and-display,removed-endpoint-invalidates-open-menu,moving-primary-open-menu-receives-live-slot-delta,moving-secondary-open-menu-receives-primary-slot-delta,mounted-open-menu-receives-live-slot-delta,linked-moving-jukebox-gui-play-stop-syncs-upgrade-slot,linked-carrier-copy-preserves-identity-and-limited-profile
			tier-upgrade-recipes:storage-tier-upgrade-recipe-linkage-matrix,moving-storage-tier-upgrade-recipe-linkage-matrix,linked-backpack-tier-upgrade-quick-move-delivery
			controller-link:breaking-first-barrel-preserves-storage-link,two-links-survive-shared-group-split,two-separate-groups-remain-linked
			controller-deposit:deposit-actions-conformance,deposit-after-chest-chunk-lifecycle,deposit-after-placed-backpack-chunk-lifecycle
			controller-manual-deposit:contents-item-filter-manual-deposit-conformance,contents-mod-filter-double-click-preserves-items,direct-barrel-tier-upgrade-keeps-controller-deposits,direct-nearly-full-barrel-tier-upgrade-uses-new-capacity,direct-locked-barrel-tier-upgrade-keeps-controller-deposits,direct-full-locked-limited-barrel-tier-upgrade-uses-new-capacity,direct-tool-linked-barrel-tier-upgrade-keeps-controller-deposits
			linked-storage-action-conformance:empty-crafting-times-out-with-slot-diagnostics,missing-and-out-of-range-entity-handles-fail-deterministically,missing-mob-index-and-menu-fail-deterministically,missing-controller-and-capabilities-fail-deterministically,inventory-mutation-is-journal-owned,qualification-and-cleanup-consumer
			linked-storage-resources:item-fluid-transfer-retains-linked-endpoint-with-own-group-pump,placed-backpack-canonical-resources,boat-minecart-share-resources-after-reload,horse-backpack-resources,storage-main-has-no-resource-capabilities
			linked-storage-menu:double-chest-primary-backpack-secondary,barrel-primary-backpack-secondary,chest-primary-backpack-secondary,shulker-primary-backpack-secondary,backpack-primary-barrel-shows-tank-and-battery-controls,backpack-primary-chest-upgrade-layout-stays-synchronized,backpack-primary-shulker-upgrade-layout-stays-synchronized
			linked-storage-sorting:sort-actions-reject-missing-menu,linked-barrels-retain-sort-mode-on-reopen,backpack-primary-sort-mode-seeds-linked-barrel
			linked-storage-controller-lifecycle:shared-group-retains-all-visual-members-across-controller-reload,remote-before-group-relinks-controller,group-before-remote-links-controller
			linked-storage-restart:prepare-canonical-mob-and-stashed-items,verify-canonical-mob-and-stashed-items-after-server-restart
			linked-storage-inception:canonical-installed-inception-rejects-disabled-and-enabled-child
			linked-storage-fluid-lock:locked-barrel-filters-canonical-fluid,locked-chest-filters-canonical-fluid,locked-shulker-filters-canonical-fluid
			linked-pump-fluid-transfer:input-from-other-linked-group,output-to-other-linked-group,input-from-ordinary-bucket,output-to-ordinary-bucket
			linked-storage-interoperability:linked-shulker-stashes-into-backpack-canonical-inventory,storage-primary-crafts-backpack-secondary
			linked-storage-mob-catcher:canonical-capture-and-menu-release,captured-mob-shows-in-barrel-secondary,captured-mob-shows-in-chest-secondary,captured-mob-shows-in-shulker-secondary
			linked-storage-settings:settings-edit-actions-reject-missing-screen,barrel-primary-backpack-settings,chest-primary-backpack-settings,shulker-primary-backpack-settings,backpack-primary-barrel-settings,backpack-primary-chest-settings,backpack-primary-shulker-settings,backpack-primary-boat-settings,backpack-primary-minecart-settings,backpack-primary-llama-settings
			jei-recipe-transfer:backpack-empty-storage-single-closed,backpack-empty-player-max-open,backpack-partial-storage-max-open,backpack-partial-player-single-closed,storage-empty-storage-single-closed,storage-empty-player-max-open,storage-partial-storage-max-open,storage-partial-player-single-closed,transfer-rejects-invalid-screen,transfer-rejects-unknown-recipe
			""";

	@Test
	void allReturnsCanonicalActionMetadataInRegistrationOrder() {
		Map<String, RegressionActionMetadata> actions = new RegressionActionRegistry().all();

		assertEquals(213, actions.size());
		String actual = actions.values().stream().sorted(Comparator.comparing(RegressionActionMetadata::id))
				.map(metadata -> metadata.id() + "|" + metadata.revision() + "|" + String.join(",", metadata.dependencies().stream().sorted().toList()))
				.reduce((first, second) -> first + "\n" + second).orElseThrow();
		assertEquals(213, CANONICAL_ACTION_METADATA.lines().count());
		assertEquals(CANONICAL_ACTION_METADATA.strip(), actual);
		assertEquals(REVISION_TWO, actions.values().stream().filter(metadata -> metadata.revision().equals("2")).map(RegressionActionMetadata::id)
				.collect(java.util.stream.Collectors.toSet()));
		assertTrue(actions.values().stream().allMatch(metadata -> Set.of("1", "2", "3").contains(metadata.revision())
				|| metadata.id().equals("assert.sleepingBagDeployment") && metadata.revision().equals("6")));
		assertTrue(actions.values().stream()
				.allMatch(metadata -> metadata.dependencies().contains("minecraft:client") || metadata.id().equals("recipeviewer.dropSettingsGhost")));
		assertEquals(CANONICAL_ACTION_ORDER.strip(), String.join("\n", actions.keySet()));
	}

	@Test
	void boundInvocationsExposeDynamicDependenciesAndValidateRegisteredOptionalProxies() {
		RegressionActionRegistry registry = new RegressionActionRegistry();
		Map<String, String> expectedDependencies = Map.of("moving", "sophisticatedstorageinmotion", "mounted", "sophisticatedstoragecreateintegration",
				"storageBlock", "sophisticatedstorage", "backpackItem", "sophisticatedbackpacks");
		for (String actionId : List.of("menu.captureLinkedRevision", "assert.linkedMenuDelta")) {
			for (Map.Entry<String, String> entry : expectedDependencies.entrySet()) {
				RegressionActionInvocation invocation = registry.require(actionId).bind(linkedMenuArguments(entry.getKey(), actionId), actionId);
				assertEquals(Set.of("minecraft:client", entry.getValue()), invocation.dependencies());
			}
		}
		Map<String, String> optionalBindings = Map.ofEntries(Map.entry("recipeviewer.dropSettingsGhost", "{}"),
				Map.entry("recipeviewer.transferRecipe", "{\"recipeResourceID\":\"minecraft:stick\"}"),
				Map.entry("assert.storageTierUpgradeRecipe", "{\"form\":\"normal\",\"recipe\":\"shaped\",\"linkage\":\"unlinked\"}"),
				Map.entry("assert.movingStorageTierUpgradeRecipe", "{\"carrier\":\"boat\",\"recipe\":\"shaped\",\"linkage\":\"unlinked\"}"),
				Map.entry("fixture.create.mountLinkedStorage", "{\"saveAs\":\"mounted\"}"), Map.entry("fixture.create.trainRig", "{\"saveAs\":\"rig\"}"),
				Map.entry("create.assembleTrain", "{\"ref\":\"rig\",\"saveAs\":\"carriage\"}"),
				Map.entry("fixture.create.mountBackpack", "{\"saveAs\":\"mounted\"}"), Map.entry("create.disassembleBackpack", "{\"ref\":\"mounted\"}"),
				Map.entry("fixture.create.setMountedBackpackSlot", "{\"ref\":\"mounted\",\"item\":\"minecraft:stone\",\"count\":1}"),
				Map.entry("fixture.create.setMountedSlot", "{\"ref\":\"mounted\",\"item\":\"minecraft:stone\",\"count\":1}"),
				Map.entry("assert.createMountedLinkedStorage", "{\"ref\":\"mounted\",\"count\":1,\"checkPresentation\":true}"),
				Map.entry("fixture.create.tankRig", "{\"saveAs\":\"rig\",\"mask\":1,\"axis\":\"y\"}"),
				Map.entry("create.assembleTank", "{\"ref\":\"rig\",\"saveAs\":\"tank\"}"), Map.entry("fixture.create.mountTankCart", "{\"saveAs\":\"tank\"}"),
				Map.entry("assert.tankMenu", "{\"slot\":0,\"item\":\"minecraft:stone\"}"), Map.entry("world.reopen", "{}"));
		optionalBindings.forEach((id, args) -> {
			assertTrue(registry.require(id) instanceof LazyOptionalRegressionAction);
			assertDoesNotThrow(() -> registry.require(id).bind(json(args), id));
		});
	}

	@Test
	void bindValidatesSettingsGhostProxyWithoutLoadingJei() {
		RegressionAction proxy = new RegressionActionRegistry().require("recipeviewer.dropSettingsGhost");

		assertTrue(proxy instanceof LazyOptionalRegressionAction);
		assertDoesNotThrow(() -> proxy.bind(json("{}"), "recipeviewer.dropSettingsGhost"));
		assertDoesNotThrow(() -> proxy.bind(json("{\"slot\":3}"), "recipeviewer.dropSettingsGhost"));
		assertThrows(IllegalArgumentException.class, () -> proxy.bind(json("{\"slot\":-1}"), "recipeviewer.dropSettingsGhost"));
		assertThrows(IllegalArgumentException.class, () -> proxy.bind(json("{\"slot\":0.5}"), "recipeviewer.dropSettingsGhost"));
		assertThrows(IllegalArgumentException.class, () -> proxy.bind(json("{\"slot\":\"3\"}"), "recipeviewer.dropSettingsGhost"));
		assertThrows(IllegalArgumentException.class, () -> proxy.bind(json("{\"slot\":3,\"extra\":true}"), "recipeviewer.dropSettingsGhost"));
	}

	@Test
	void bindValidatesRecipeTransferProxyWithoutLoadingJei() {
		RegressionAction proxy = new RegressionActionRegistry().require("recipeviewer.transferRecipe");

		assertTrue(proxy instanceof LazyOptionalRegressionAction);
		assertDoesNotThrow(() -> proxy.bind(json("{\"recipeResourceID\":\"minecraft:stick\"}"), "recipeviewer.transferRecipe"));
		assertDoesNotThrow(() -> proxy.bind(json("{\"recipeResourceID\":\"minecraft:stick\",\"maxTransfer\":true}"), "recipeviewer.transferRecipe"));
		assertThrows(IllegalArgumentException.class, () -> proxy.bind(json("{}"), "recipeviewer.transferRecipe"));
		assertThrows(IllegalArgumentException.class, () -> proxy.bind(json("{\"recipeResourceID\":3}"), "recipeviewer.transferRecipe"));
		assertThrows(IllegalArgumentException.class, () -> proxy.bind(json("{\"recipeResourceID\":\"not a resource id\"}"), "recipeviewer.transferRecipe"));
		assertThrows(IllegalArgumentException.class,
				() -> proxy.bind(json("{\"recipeResourceID\":\"minecraft:stick\",\"maxTransfer\":1}"), "recipeviewer.transferRecipe"));
		for (String invalid : List.of("", ":stick", "minecraft:")) {
			assertThrows(IllegalArgumentException.class, () -> proxy.bind(json("{\"recipeResourceID\":\"" + invalid + "\"}"), "recipeviewer.transferRecipe"),
					invalid);
		}
	}

	@Test
	void peerActionsBindOnlySupportedGuestOperations() {
		var registry = new RegressionActionRegistry();
		var peer = registry.require("peer.action");

		assertEquals(Set.of("minecraft:client", "sophisticatedcore"), peer.bind(json("""
				{"action":"assert.upgradeSlot","args":{"slot":9,"item":"minecraft:oak_planks","count":4}}
				"""), "guest preview").dependencies());
		assertThrows(IllegalArgumentException.class, () -> peer.bind(json("""
				{"action":"await.menu","args":{"kind":"backpackItem"}}
				"""), "guest menu"));
		assertThrows(IllegalArgumentException.class, () -> peer.bind(json("""
				{"action":"menu.clickUpgradeSlot","args":{"slot":9}}
				"""), "guest click"));
		assertThrows(IllegalArgumentException.class, () -> registry.require("peer.connect").bind(json("""
				{"port":25565}
				"""), "guest connection"));
	}

	@Test
	void catalogJsonExposesIndexedSuitesAndActionMetadata() {
		Map<String, RegressionSuite> suites = RegressionCoordinator.loadSuites();
		JsonObject catalog = json(RegressionEndpoints.catalogJson(new RegressionActionRegistry().all(), suites));

		assertEquals(43, suites.size());
		assertEquals(369, suites.values().stream().mapToInt(suite -> suite.tests().size()).sum());
		assertEquals(suites.keySet().stream().toList(), catalog.getAsJsonArray("suites").asList().stream().map(element -> element.getAsString()).toList());
		assertEquals(213, catalog.getAsJsonObject("actions").size());
		assertEquals(CANONICAL_SUITE_TESTS.strip().lines().toList(), suites.values().stream()
				.map(suite -> suite.suiteId() + ":" + String.join(",", suite.tests().stream().map(RegressionTest::id).toList())).toList());
		assertEquals(List.of(CANONICAL_ACTION_ORDER.strip().split("\\R")), catalog.getAsJsonObject("actions").keySet().stream().toList());
		for (RegressionSuite suite : suites.values()) {
			assertEquals(suite.tests().stream().map(RegressionTest::id).toList(),
					catalog.getAsJsonObject("suiteTests").getAsJsonArray(suite.suiteId()).asList().stream().map(element -> element.getAsString()).toList());
		}
		for (String line : CANONICAL_ACTION_METADATA.strip().split("\\R")) {
			String[] entry = line.split("\\|", 3);
			JsonObject serialized = catalog.getAsJsonObject("actions").getAsJsonObject(entry[0]);
			assertEquals(entry[1], serialized.get("revision").getAsString());
			assertEquals(List.of(entry[2].split(",")),
					serialized.getAsJsonArray("dependencies").asList().stream().map(element -> element.getAsString()).sorted().toList());
		}
	}

	@Test
	void statusEndpointSerializationExposesDtoTimingsAndFailedCleanup() {
		RegressionResultModel.StepResult passed = new RegressionResultModel.StepResult("first", "menu.close", "passed", "", 1.25);
		RegressionResultModel.StepResult failed = new RegressionResultModel.StepResult("second", "menu.close", "failed", "failure", 2.5);
		RegressionResultModel.RuntimeConformanceResult conformance = new RegressionResultModel.RuntimeConformanceResult("probe", "passed", "", List.of(passed),
				3.75);
		RegressionResultModel.CleanupResult cleanup = new RegressionResultModel.CleanupResult("case", "failed", "Cleanup failed");
		RegressionResultModel.RunStatus status = new RegressionResultModel.RunStatus(false, "suite/case", "suite", "case", "failed", "Cleanup failed",
				List.of(), List.of(failed), List.of(conformance), Map.of(), 10.5, 4.25, List.of(cleanup), "execution");
		JsonObject result = json(RegressionEndpoints.statusJson(status));
		assertEquals(10.5, result.get("durationMillis").getAsDouble());
		assertEquals(4.25, result.get("testDurationMillis").getAsDouble());
		assertEquals(2.5, result.getAsJsonArray("steps").get(0).getAsJsonObject().get("durationMillis").getAsDouble());
		assertEquals(3.75, result.getAsJsonArray("runtimeConformance").get(0).getAsJsonObject().get("durationMillis").getAsDouble());
		assertEquals(1.25, result.getAsJsonArray("runtimeConformance").get(0).getAsJsonObject().getAsJsonArray("steps").get(0).getAsJsonObject()
				.get("durationMillis").getAsDouble());
		assertEquals("failed", result.getAsJsonArray("cleanup").get(0).getAsJsonObject().get("outcome").getAsString());
		assertTrue(result.has("phase"));
	}

	@Test
	void rerunCommandPreservesDirectHttpRequestOptionsWithoutFrontendContext() {
		JsonObject request = json("""
				{"suiteId":"backpack-pickup","testId":"basic-pickup-allows-diamond",
				"conformanceFailureAction":"backpack.configurePickup","actionFailureAfter":"fixture.itemEntity.spawn",
				"preparationToken":"token'quoted","cleanupFailure":true}
				""");

		String command = RegressionEndpoints.rerunCommand(request, 49184);

		assertEquals("pwsh -NoProfile -File scripts/dev-client/regression.ps1 -Command run"
				+ " -Suite 'backpack-pickup' -Test 'basic-pickup-allows-diamond' -BaseUrl 'http://127.0.0.1:49184'"
				+ " -ConformanceFailureAction 'backpack.configurePickup' -ActionFailureAfter 'fixture.itemEntity.spawn'"
				+ " -PreparationToken 'token''quoted' -CleanupFailure", command);
		assertEquals("pwsh -NoProfile -File scripts/dev-client/regression.ps1 -Command run -Suite 'test' -Test 'case' -BaseUrl 'http://127.0.0.1:1234'",
				RegressionEndpoints.rerunCommand(json("{\"suiteId\":\"test\",\"testId\":\"case\"}"), 1234));
	}

	@Test
	void idleStatusEndpointSerializationHasRunnerTimingFields() {
		JsonObject result = json(RegressionEndpoints.statusJson(RegressionResultModel.RunStatus.idle()));
		assertEquals(0, result.get("durationMillis").getAsDouble());
		assertEquals(0, result.get("testDurationMillis").getAsDouble());
	}

	@Test
	void qualifyKeepsMovingTestsRunnableAndSkipsOnlyMountedCreateTestsWithoutCreateIntegration() {
		RegressionActionRegistry registry = new RegressionActionRegistry();
		RegressionTest moving = test("moving",
				registry.require("menu.captureLinkedRevision").bind(json("{\"kind\":\"moving\",\"ref\":\"moving\",\"saveAs\":\"baseline\"}"), "moving"));
		RegressionTest mounted = test("mounted",
				registry.require("menu.captureLinkedRevision").bind(json("{\"kind\":\"mounted\",\"ref\":\"mounted\",\"saveAs\":\"baseline\"}"), "mounted"));
		RegressionSuite suite = new RegressionSuite(2, "linked", Set.of("minecraft:client"), "testCell", List.of(moving, mounted));
		List<RegressionResultModel.ConformanceResult> movingResults = RegressionCoordinator.qualify(suite, moving, "",
				dependency -> !dependency.equals("sophisticatedstoragecreateintegration"));
		List<RegressionResultModel.ConformanceResult> mountedResults = RegressionCoordinator.qualify(suite, mounted, "",
				dependency -> !dependency.equals("sophisticatedstoragecreateintegration"));
		assertTrue(movingResults.stream().allMatch(RegressionResultModel.ConformanceResult::passed));
		assertFalse(mountedResults.stream().allMatch(RegressionResultModel.ConformanceResult::passed));
		assertEquals(List.of("sophisticatedstoragecreateintegration"),
				mountedResults.stream().filter(result -> !result.passed()).map(RegressionResultModel.ConformanceResult::dependency).toList());
	}

	@Test
	void qualifySkipsDeclaredMovingAndCoreCapabilitiesUntilTheyAreProvidedWithoutStartingOptionalActions() {
		RegressionActionRegistry registry = new RegressionActionRegistry();
		Map<String, RegressionSuite> suites = RegressionCoordinator.loadSuites();
		Map<String, String> unavailableCapabilities = Map.of("moving-linked-storage", "sophisticatedstorageinmotion", "linked-storage-interoperability",
				"sophisticatedcore");

		assertTrue(registry.require("assert.movingStorageTierUpgradeRecipe") instanceof LazyOptionalRegressionAction);
		assertTrue(registry.require("recipeviewer.dropSettingsGhost") instanceof LazyOptionalRegressionAction);
		unavailableCapabilities.forEach((suiteId, unavailableCapability) -> {
			RegressionSuite suite = suites.get(suiteId);
			RegressionTest test = suite.tests().stream()
					.filter(candidate -> candidate.steps().stream().anyMatch(step -> step.action().dependencies().contains(unavailableCapability))).findFirst()
					.orElse(suite.tests().get(0));

			List<RegressionResultModel.ConformanceResult> unavailable = RegressionCoordinator.qualify(suite, test, "",
					capability -> !capability.equals(unavailableCapability));
			List<RegressionResultModel.ConformanceResult> available = RegressionCoordinator.qualify(suite, test, "", capability -> true);

			assertTrue(unavailable.stream().anyMatch(result -> result.dependency().equals(unavailableCapability) && !result.passed()));
			assertTrue(available.stream().allMatch(RegressionResultModel.ConformanceResult::passed));
		});
		assertTrue(registry.require("assert.movingStorageTierUpgradeRecipe") instanceof LazyOptionalRegressionAction);
		assertTrue(registry.require("recipeviewer.dropSettingsGhost") instanceof LazyOptionalRegressionAction);
	}

	private static RegressionTest test(String id, RegressionActionInvocation invocation) {
		return new RegressionTest(id, Set.of(), 1, false, List.of(new RegressionStep("step", invocation)));
	}

	private static JsonObject linkedMenuArguments(String kind, String actionId) {
		String common = "\"kind\":\"" + kind + "\"" + (kind.equals("moving") || kind.equals("mounted") ? ",\"ref\":\"linked\"" : "");
		return actionId.equals("menu.captureLinkedRevision")
				? json("{" + common + ",\"saveAs\":\"baseline\"}")
				: json("{" + common + ",\"baseline\":\"baseline\",\"item\":\"minecraft:stone\",\"count\":1}");
	}

	private static JsonObject json(String value) {
		return JsonParser.parseString(value).getAsJsonObject();
	}
}
