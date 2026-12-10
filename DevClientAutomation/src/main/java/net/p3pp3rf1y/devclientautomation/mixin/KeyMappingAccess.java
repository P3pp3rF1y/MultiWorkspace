package net.p3pp3rf1y.devclientautomation.mixin;

import net.minecraft.client.KeyMapping;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** Raw mapping state for the background attack diagnostic, independent of NeoForge GUI key contexts. */
@Mixin(KeyMapping.class)
public interface KeyMappingAccess {
	@Accessor("isDown")
	boolean devClientAutomation$rawDown();

	@Accessor("clickCount")
	int devClientAutomation$queuedClicks();

	@Accessor("clickCount")
	void devClientAutomation$setQueuedClicks(int value);
}
