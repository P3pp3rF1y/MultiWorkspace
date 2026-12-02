package net.p3pp3rf1y.devclientautomation.regression.actions;

import com.google.gson.JsonObject;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;

import java.util.Set;

public final class SableAssembleAreaAction extends SableAssembleAction<SableAssembleAreaAction.Arguments> {
	public record Arguments(String saveAs, int height) {
	}

	public SableAssembleAreaAction() {
		super("sable.assembleArea");
	}

	@Override
	protected Arguments parseArguments(JsonObject args, String description) {
		requireOnly(args, Set.of("saveAs", "height"), description);
		return new Arguments(RegressionValueStore.requireName(requireString(args, "saveAs", description)), requirePositiveInt(args, "height", description));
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
		return arguments.height();
	}

	@Override
	protected BlockPos commandAnchor(Arguments arguments, BlockPos target, int height) {
		return target;
	}

	@Override
	protected String command(Arguments arguments, BlockPos anchor) {
		BlockPos end = anchor.above(arguments.height() - 1);
		return "sable assemble area " + anchor.getX() + " " + anchor.getY() + " " + anchor.getZ() + " " + end.getX() + " " + end.getY() + " " + end.getZ();
	}
}
