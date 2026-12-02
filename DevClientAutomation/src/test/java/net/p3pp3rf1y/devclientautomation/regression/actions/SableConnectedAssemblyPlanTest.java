package net.p3pp3rf1y.devclientautomation.regression.actions;

import net.minecraft.core.BlockPos;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class SableConnectedAssemblyPlanTest {
	@Test
	void forTankAnchorsOneHighColumnAtLowerTankWithCapacityForSupport() {
		BlockPos lower = new BlockPos(12, 64, -8);

		SableConnectedAssemblyPlan.Plan plan = SableConnectedAssemblyPlan.forTank(lower, 1);

		assertEquals(lower, plan.anchor());
		assertEquals(2, plan.capacity());
	}

	@Test
	void forTankAnchorsTwoHighColumnAtUpperTankWithCapacityForSupport() {
		BlockPos lower = new BlockPos(12, 64, -8);

		SableConnectedAssemblyPlan.Plan plan = SableConnectedAssemblyPlan.forTank(lower, 2);

		assertEquals(lower.above(), plan.anchor());
		assertEquals(3, plan.capacity());
	}

	@Test
	void forTankAnchorsThreeHighColumnAtTopWithCapacityForSupport() {
		BlockPos lower = new BlockPos(12, 64, -8);

		SableConnectedAssemblyPlan.Plan plan = SableConnectedAssemblyPlan.forTank(lower, 3);

		assertEquals(lower.above(2), plan.anchor());
		assertEquals(4, plan.capacity());
	}
}
