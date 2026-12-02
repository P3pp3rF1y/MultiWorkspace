package net.p3pp3rf1y.devclientautomation.regression.actions;

import net.minecraft.core.BlockPos;

final class SableConnectedAssemblyPlan {
	private SableConnectedAssemblyPlan() {
	}

	static Plan forTank(BlockPos lower, int height) {
		if (height < 1) {
			throw new IllegalArgumentException("Connected tank height must be positive");
		}
		return new Plan(lower.above(height - 1), height + 1);
	}

	record Plan(BlockPos anchor, int capacity) {
	}
}
