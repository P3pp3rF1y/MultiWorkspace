package net.p3pp3rf1y.devclientautomation.regression.actions;

import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class UpgradeSlotActionContractTest {
	private static final AssertUpgradeSlotAction.Arguments STABLE = new AssertUpgradeSlotAction.Arguments(0, 0, "minecraft:oak_planks", 1, 100, 25);

	@Test
	void bindsExactUpgradeTabAndRejectsInvalidArguments() {
		OpenUpgradeTabAction action = new OpenUpgradeTabAction();
		var defaults = RegressionActionTestSupport.arguments(RegressionActionTestSupport.bind(action, "{}"), OpenUpgradeTabAction.Arguments.class);
		assertEquals(0, defaults.upgrade());
		RegressionActionTestSupport.bind(action, "{\"upgrade\":1}");
		assertThrows(IllegalArgumentException.class, () -> RegressionActionTestSupport.bind(action, "{\"upgrade\":-1}"));
		assertThrows(IllegalArgumentException.class, () -> RegressionActionTestSupport.bind(action, "{\"unknown\":1}"));
	}

	@Test
	void bindsExplicitRefillSettingAndRejectsInvalidArguments() {
		SetCraftingRefillAction action = new SetCraftingRefillAction();
		var defaults = RegressionActionTestSupport.arguments(RegressionActionTestSupport.bind(action, "{\"enabled\":true}"),
				SetCraftingRefillAction.Arguments.class);
		assertEquals(0, defaults.upgrade());
		assertEquals(true, defaults.enabled());
		RegressionActionTestSupport.bind(action, "{\"upgrade\":1,\"enabled\":false}");
		assertThrows(IllegalArgumentException.class, () -> RegressionActionTestSupport.bind(action, "{}"));
		assertThrows(IllegalArgumentException.class, () -> RegressionActionTestSupport.bind(action, "{\"enabled\":\"true\"}"));
		assertThrows(IllegalArgumentException.class, () -> RegressionActionTestSupport.bind(action, "{\"upgrade\":-1,\"enabled\":true}"));
		assertThrows(IllegalArgumentException.class, () -> RegressionActionTestSupport.bind(action, "{\"enabled\":true,\"unknown\":1}"));
	}

	@Test
	void bindsExactUpgradeAndSlotAndRejectsInvalidTargets() {
		ClickUpgradeSlotAction action = new ClickUpgradeSlotAction();
		var defaults = RegressionActionTestSupport.arguments(RegressionActionTestSupport.bind(action, "{}"), ClickUpgradeSlotAction.Arguments.class);
		assertEquals(0, defaults.upgrade());
		assertEquals(0, defaults.slot());
		assertEquals("pickup", defaults.click());
		assertEquals(0, defaults.button());
		RegressionActionTestSupport.bind(action, "{\"upgrade\":1,\"slot\":9}");
		RegressionActionTestSupport.bind(action, "{\"slot\":9,\"click\":\"quickMove\",\"button\":1}");
		assertThrows(IllegalArgumentException.class, () -> RegressionActionTestSupport.bind(action, "{\"upgrade\":-1}"));
		assertThrows(IllegalArgumentException.class, () -> RegressionActionTestSupport.bind(action, "{\"slot\":-1}"));
		assertThrows(IllegalArgumentException.class, () -> RegressionActionTestSupport.bind(action, "{\"click\":\"other\"}"));
		assertThrows(IllegalArgumentException.class, () -> RegressionActionTestSupport.bind(action, "{\"button\":2}"));
		assertThrows(IllegalArgumentException.class, () -> RegressionActionTestSupport.bind(action, "{\"unknown\":1}"));
	}

	@Test
	void bindsEmptyAndNonemptyExpectationsWithBoundedWaits() {
		AssertUpgradeSlotAction action = new AssertUpgradeSlotAction();
		var defaults = RegressionActionTestSupport.arguments(RegressionActionTestSupport.bind(action, "{\"item\":\"minecraft:oak_planks\"}"),
				AssertUpgradeSlotAction.Arguments.class);
		assertEquals(1, defaults.count());
		assertEquals(100, defaults.timeoutTicks());
		assertEquals(0, defaults.stableTicks());
		assertFalse(AssertUpgradeSlotAction.usesStableWindow(defaults));
		assertTrue(AssertUpgradeSlotAction.usesStableWindow(STABLE));
		RegressionActionTestSupport.bind(action, "{\"slot\":9,\"item\":\"minecraft:air\",\"count\":0,\"timeoutTicks\":5,\"stableTicks\":3}");
		assertThrows(IllegalArgumentException.class, () -> RegressionActionTestSupport.bind(action, "{}"));
		assertThrows(IllegalArgumentException.class, () -> RegressionActionTestSupport.bind(action, "{\"item\":\"minecraft:air\",\"count\":-1}"));
		assertThrows(IllegalArgumentException.class, () -> RegressionActionTestSupport.bind(action, "{\"item\":\"minecraft:air\",\"timeoutTicks\":0}"));
		assertThrows(IllegalArgumentException.class, () -> RegressionActionTestSupport.bind(action, "{\"item\":\"minecraft:air\",\"stableTicks\":-1}"));
		assertThrows(IllegalArgumentException.class, () -> RegressionActionTestSupport.bind(action, "{\"item\":\"minecraft:air\",\"unknown\":1}"));
	}

	@Test
	void duplicateAndUnpairedHistoryCannotCreditTheWindow() {
		var window = new AssertUpgradeSlotAction.StableWindow<String>();
		publishMatches(window, 1, 30);
		assertEquals(0, window.read(true).elapsed());
		publishMatches(window, 30, 30);
		assertEquals(RegressionActionProgress.WAITING, window.read(true).progress(STABLE, 31));
		assertEquals(0, window.read(true).elapsed());
	}

	@Test
	void sparseClientReadsKeepTheContinuousServerRunAndPassAtExactlyTwentyFive() {
		var window = new AssertUpgradeSlotAction.StableWindow<String>();
		publishMatches(window, 100, 100);
		assertEquals(0, window.read(true).elapsed());
		publishMatches(window, 101, 124);
		assertEquals(24, window.read(true).elapsed());
		assertEquals(RegressionActionProgress.WAITING, window.read(true).progress(STABLE, 99));
		publishMatches(window, 125, 125);
		assertEquals(25, window.read(true).elapsed());
		assertEquals(RegressionActionProgress.PASSED, window.read(true).progress(STABLE, 100));
	}

	@Test
	void publishRestartsContinuityAfterAServerTickGap() {
		var window = new AssertUpgradeSlotAction.StableWindow<String>();
		publishMatches(window, 1, 2);
		window.read(true);
		publishMatches(window, 3, 5);

		publishMatches(window, 7, 9);

		assertEquals(0, window.read(true).elapsed());
		assertEquals(7, window.read(true).sample().runStart());
	}

	@Test
	void publishPreservesAMismatchWhenTheSameTickIsRepublished() {
		var window = new AssertUpgradeSlotAction.StableWindow<String>();
		publishMatches(window, 1, 9);
		window.read(true);

		window.publish(10, false, "air", "stack mismatch");
		publishMatches(window, 10, 10);

		assertFalse(window.read(true).sample().matched());
	}

	@Test
	void readStartsANewPairedBaselineAfterAMismatch() {
		var window = new AssertUpgradeSlotAction.StableWindow<String>();
		publishMatches(window, 1, 9);
		window.read(true);
		window.publish(10, false, "air", "stack mismatch");

		publishMatches(window, 11, 12);

		assertEquals(0, window.read(true).elapsed());
	}

	@Test
	void publishRestartsTheServerRunAfterIdentityLoss() {
		var window = new AssertUpgradeSlotAction.StableWindow<String>();
		publishMatches(window, 1, 12);
		window.read(true);

		window.publish(13, false, "air", "identity changed");
		publishMatches(window, 14, 16);

		assertEquals(0, window.read(true).elapsed());
		assertEquals(14, window.read(true).sample().runStart());
	}

	@Test
	void clientMismatchResetsPairedBaselineButNotTheServerRun() {
		var window = new AssertUpgradeSlotAction.StableWindow<String>();
		publishMatches(window, 1, 1);
		window.read(true);
		publishMatches(window, 2, 20);
		assertEquals(0, window.read(false).elapsed());
		assertEquals(0, window.read(true).elapsed()); // Do not re-pair against the sample predating recovery.
		publishMatches(window, 21, 28);
		assertEquals(0, window.read(true).elapsed());
		assertEquals(1, window.read(true).sample().runStart());
		publishMatches(window, 29, 52);
		assertEquals(24, window.read(true).elapsed());
		assertEquals(RegressionActionProgress.FAILED, window.read(true).progress(STABLE, 100));
	}

	@Test
	void caseRestorationAndRepeatedCloseRejectPublicationFromAnInFlightCallback() {
		var window = new AssertUpgradeSlotAction.StableWindow<String>();
		publishMatches(window, 10, 10);
		RegressionExecutionContext context = new RegressionExecutionContext("upgrade-slot-window-contract", Map.of());
		context.registerClientRestoration("window", window::close);
		AssertUpgradeSlotAction.ServerSample<String> before = window.read(true).sample();
		Runnable pendingPublication = () -> window.publish(11, true, "late copy", "matched");
		context.cleanupClientState();
		window.close();
		pendingPublication.run();
		assertEquals(before, window.read(true).sample());
		assertEquals(0, window.read(true).elapsed());
	}

	private static void publishMatches(AssertUpgradeSlotAction.StableWindow<String> window, int first, int last) {
		for (int tick = first; tick <= last; tick++) {
			window.publish(tick, true, "plank", "matched");
		}
	}
}
