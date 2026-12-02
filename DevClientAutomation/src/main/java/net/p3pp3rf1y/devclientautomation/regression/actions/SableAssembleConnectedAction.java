package net.p3pp3rf1y.devclientautomation.regression.actions;

import com.google.gson.JsonObject;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.p3pp3rf1y.sophisticatedstorage.block.TankBlockEntity;

import java.util.Set;

public final class SableAssembleConnectedAction extends SableAssembleAction<SableAssembleConnectedAction.Arguments> {
	public record Arguments(String saveAs, int capacity) {
	}

	public SableAssembleConnectedAction() {
		super("sable.assembleConnected");
	}

	@Override
	protected Arguments parseArguments(JsonObject args, String description) {
		requireOnly(args, Set.of("saveAs", "capacity"), description);
		return new Arguments(RegressionValueStore.requireName(requireString(args, "saveAs", description)), requirePositiveInt(args, "capacity", description));
	}

	@Override
	protected RegressionValueContract values(Arguments arguments) {
		return RegressionValueContract.producing(arguments.saveAs(), RegressionValueTypes.SABLE_SUB_LEVEL);
	}

	@Override
	protected String saveAs(Arguments arguments) {
		return arguments.saveAs();
	}

	@Override
	protected int height(Arguments arguments, ServerLevel level, BlockPos target) {
		if (!(level.getBlockEntity(target) instanceof TankBlockEntity tank)) {
			throw RegressionActionFailure.assertion("Connected Sable assembly requires the lower tank segment at the target");
		}
		SableConnectedAssemblyPlan.Plan plan = SableConnectedAssemblyPlan.forTank(target, tank.getHeight());
		if (arguments.capacity() != plan.capacity()) {
			throw RegressionActionFailure.assertion("Connected Sable assembly capacity must include the tank segments and direct support block");
		}
		return tank.getHeight();
	}

	@Override
	protected BlockPos commandAnchor(Arguments arguments, BlockPos target, int height) {
		return SableConnectedAssemblyPlan.forTank(target, height).anchor();
	}

	@Override
	protected boolean includesSupportingBlock(Arguments arguments) {
		return true;
	}

	@Override
	protected String command(Arguments arguments, BlockPos anchor) {
		return "sable assemble connected " + anchor.getX() + " " + anchor.getY() + " " + anchor.getZ() + " " + arguments.capacity();
	}
}
