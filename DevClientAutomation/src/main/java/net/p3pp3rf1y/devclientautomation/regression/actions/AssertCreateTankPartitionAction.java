package net.p3pp3rf1y.devclientautomation.regression.actions;

import com.google.gson.JsonObject;
import com.simibubi.create.content.contraptions.AbstractContraptionEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraftforge.fluids.capability.IFluidHandler;
import net.p3pp3rf1y.sophisticatedstorage.block.TankBlockEntity;
import net.p3pp3rf1y.sophisticatedstorage.block.TankStorageWrapper;
import net.p3pp3rf1y.sophisticatedstoragecreateintegration.storage.MountedTankStorage;

import java.util.HashSet;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

public final class AssertCreateTankPartitionAction extends TypedRegressionAction<AssertCreateTankPartitionAction.Arguments> {
	public record Arguments(String ref, String phase, int angle, int lift) {
	}
	public AssertCreateTankPartitionAction() {
		super("assert.createTankPartition", "1", Set.of(CLIENT_CAPABILITY, "sophisticatedstoragecreateintegration"));
	}
	@Override
	protected Arguments parseArguments(JsonObject args, String description) {
		requireOnly(args, Set.of("ref", "phase", "angle", "lift"), description);
		String phase = requireString(args, "phase", description);
		if (!Set.of("assembled", "disassembled").contains(phase))
			throw new IllegalArgumentException(description + " phase must be assembled or disassembled");
		int angle = optionalNonNegativeInt(args, "angle", 0, description);
		if (!Set.of(0, 90, 180, 270).contains(angle))
			throw new IllegalArgumentException("Expected quarter turn");
		return new Arguments(RegressionValueStore.requireName(requireString(args, "ref", description)), phase, angle,
				optionalNonNegativeInt(args, "lift", 0, description));
	}
	@Override
	protected RegressionValueContract values(Arguments args) {
		return RegressionValueContract.consuming(args.ref(), RegressionValueTypes.MOUNTED_TANK);
	}
	@Override
	protected RegressionActionExecution start(RegressionExecutionContext context, Arguments args) {
		return new TickRegressionActionExecution(context) {
			private CompletableFuture<Void> future;
			@Override
			public RegressionActionProgress tick() {
				if (future == null)
					future = context.onServer(player -> {
						MountedTankHandle handle = context.values().require(args.ref(), MountedTankHandle.class);
						if (args.phase().equals("disassembled") && args.angle() != 0)
							verifyRotated(player, handle.rig(), args.angle(), args.lift());
						else
							verify(player, handle, args.phase());
					});
				return await(future);
			}
		};
	}
	private static void verifyRotated(ServerPlayer player, CreateTankRig rig, int angle, int lift) {
		Set<UUID> identities = new HashSet<>();
		TankStorageWrapper inverted = null;
		for (int index = 0; index < rig.height(); index++) {
			int x = -1;
			int y = index;
			int z = 0;
			if (rig.axis().equals("x")) {
				y = angle == 180 ? -index : 0;
				z = angle == 90 ? index : angle == 270 ? -index : 0;
			} else if (rig.axis().equals("z")) {
				x = angle == 90 ? -index : angle == 270 ? index : 1;
				y = angle == 90 ? -1 : angle == 270 ? 1 : -index;
			} else
				throw RegressionActionFailure.infrastructure("Rotated oracle requires X or Z axis");
			BlockPos pos = rig.source().east().offset(x, y + lift, z);
			if (!(player.level().getBlockEntity(pos) instanceof TankBlockEntity tank))
				throw RegressionActionFailure.assertion("Rotated segment " + index + " missing at " + pos);
			TankBlockEntity primary = tank.getPrimary().orElseThrow(() -> RegressionActionFailure.assertion("Stale rotated primary"));
			TankStorageWrapper wrapper = tank.getStorageWrapper();
			int height = angle == 180 ? rig.height() : 1;
			int capacity = angle == 180 ? rig.height() * 64000 : index == 0 ? 64000 : 32000;
			if (primary.getHeight() != height || wrapper.getCapacity() != capacity || wrapper.getTankFluidHandler().getFluidInTank(0).getAmount() != capacity)
				throw RegressionActionFailure.assertion("Rotated topology/fluid mismatch at " + pos);
			boolean originalOwner = angle == 180 || index == 0;
			if (wrapper.getUpgradeHandler().getSlotWrappers().size() != (originalOwner ? 1 : 0)
					|| wrapper.getContainerInventory().getStackInSlot(1).getCount() != (originalOwner ? 2 : 0)
					|| wrapper.getContainerInventory().getStackInSlot(3).getCount() != (originalOwner ? 3 : 0))
				throw RegressionActionFailure.assertion("Rotated upgrade/container ownership changed");
			UUID id = wrapper.getContentsUuid().orElseThrow();
			if (angle == 180) {
				if (inverted != null && inverted != wrapper || !id.equals(rig.contentsId())
						|| !primary.getBlockPos().equals(rig.source().east().offset(rig.axis().equals("z") ? 1 : -1, lift - rig.height() + 1, 0)))
					throw RegressionActionFailure.assertion("Inverted primary is not the physical bottom");
				inverted = wrapper;
			} else if (!identities.add(id) || index == 0 != id.equals(rig.contentsId()))
				throw RegressionActionFailure.assertion("Rotated singleton identity duplicated");
		}
	}
	private static void verify(ServerPlayer player, MountedTankHandle handle, String phase) {
		CreateTankRig rig = handle.rig();
		boolean assembled = phase.equals("assembled");
		AbstractContraptionEntity entity = assembled ? handle.requireServer(player) : null;
		Set<UUID> identities = new HashSet<>();
		int expectedMountedCapacity = 0;
		for (int first = 0; first < rig.height();) {
			boolean selected = (rig.mask() & 1 << first) != 0;
			int end = first + 1;
			while (end < rig.height() && (rig.mask() & 1 << end) != 0 == selected)
				end++;
			int height = end - first;
			int capacity = height * (first == 0 ? 64000 : 32000);
			if (selected)
				expectedMountedCapacity += capacity;
			TankStorageWrapper owner = null;
			for (int index = first; index < end; index++) {
				TankStorageWrapper wrapper;
				if (assembled && selected) {
					BlockPos local = rig.source().above(index).subtract(entity.getContraption().anchor);
					if (!(entity.getContraption().getStorage().getAllItemStorages().get(local) instanceof MountedTankStorage mounted))
						throw RegressionActionFailure.assertion("Missing mounted segment " + index);
					BlockPos expectedOwner = rig.source().above(first).subtract(entity.getContraption().anchor);
					if (!mounted.getOwnerPos().equals(expectedOwner))
						throw RegressionActionFailure.assertion("Wrong mounted primary at " + index);
					wrapper = (TankStorageWrapper) mounted.getStorageWrapper();
				} else {
					if (!(player.level().getBlockEntity(rig.source().above(index)) instanceof TankBlockEntity tank))
						throw RegressionActionFailure.assertion("Missing placed segment " + index);
					TankBlockEntity primary = tank.getPrimary().orElseThrow(() -> RegressionActionFailure.assertion("Stale primary reference"));
					if (!primary.getBlockPos().equals(rig.source().above(first)) || primary.getHeight() != height)
						throw RegressionActionFailure.assertion("Incorrect placed topology at " + index);
					wrapper = tank.getStorageWrapper();
				}
				if (owner != null && wrapper != owner)
					throw RegressionActionFailure.assertion("Segment does not share its primary's wrapper");
				owner = wrapper;
			}
			if (owner.getCapacity() != capacity || owner.getTankFluidHandler().getFluidInTank(0).getAmount() != capacity)
				throw RegressionActionFailure.assertion("Split run " + first + " must retain exactly " + capacity + " mB");
			if (owner.getUpgradeHandler().getSlotWrappers().size() != (first == 0 ? 1 : 0))
				throw RegressionActionFailure.assertion("Upgrades did not stay exclusively with original bottom");
			for (int slot = 0; slot < 4; slot++) {
				ItemStack stack = owner.getContainerInventory().getStackInSlot(slot);
				int count = first == 0 && (slot == 1 || slot == 3) ? (slot == 1 ? 2 : 3) : 0;
				if (stack.getCount() != count || count > 0 && !stack.is(Items.BUCKET))
					throw RegressionActionFailure.assertion("Container ownership changed at run " + first + " slot " + slot);
			}
			String name = owner.getTankFluidHandler().getFluidInTank(0).getTag() == null
					? ""
					: owner.getTankFluidHandler().getFluidInTank(0).getTag().getCompound("display").getString("Name");
			Component fluidName = Component.Serializer.fromJson(name);
			if (fluidName == null || !fluidName.getString().equals("Regression fluid"))
				throw RegressionActionFailure.assertion("Fluid components were lost");
			UUID id = owner.getContentsUuid().orElseThrow();
			if (!identities.add(id) || first == 0 != id.equals(rig.contentsId()))
				throw RegressionActionFailure.assertion("Split identities were duplicated or original bottom identity was lost");
			first = end;
		}
		if (assembled) {
			IFluidHandler fluids = entity.getContraption().getStorage().getFluids();
			int total = 0;
			for (int i = 0; i < fluids.getTanks(); i++)
				total += fluids.getTankCapacity(i);
			if (total != expectedMountedCapacity)
				throw RegressionActionFailure.assertion("Mounted capacity counted more than once: " + total);
		}
	}
}
