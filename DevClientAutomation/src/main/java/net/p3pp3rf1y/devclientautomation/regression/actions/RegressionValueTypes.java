package net.p3pp3rf1y.devclientautomation.regression.actions;

/** JVM-loadable keys for existing action values; actions may declare further binary type names. */
public final class RegressionValueTypes {
	private static final String PACKAGE = "net.p3pp3rf1y.devclientautomation.regression.actions.";
	public static final String UUID = "java.util.UUID";
	public static final String ITEM_STACK = "net.minecraft.world.item.ItemStack";
	public static final String MOVING_STORAGE = PACKAGE + "MovingStorageEntityHandle";
	public static final String TANK_RIG = PACKAGE + "CreateTankRig";
	public static final String MOUNTED_TANK = PACKAGE + "MountedTankHandle";
	public static final String TRAIN_RIG = PACKAGE + "CreateTrainRig";
	public static final String CARRIAGE = PACKAGE + "CreateCarriageHandle";
	public static final String MOUNTED_STORAGE = PACKAGE + "MountedLinkedStorageHandle";
	public static final String MENU_BASELINE = PACKAGE + "CaptureLinkedMenuRevisionAction$Baseline";
	public static final String NESTED_STORAGE = PACKAGE + "NestedMovingStorageSnapshot";
	public static final String RESOURCE_PROBE = PACKAGE + "StorageResourceCacheAction$Probe";
	public static final String ITEM_ENTITY = PACKAGE + "ItemEntityHandle";
	public static final String VANILLA_MENU = PACKAGE + "VanillaMenuHandle";
	public static final String HELD_BACKPACK_JUKEBOX_BASELINE = PACKAGE + "AssertHeldBackpackJukeboxPlaybackAction$Baseline";
	public static final String SABLE_SUB_LEVEL = PACKAGE + "SableSubLevelHandle";

	private RegressionValueTypes() {
	}
}
