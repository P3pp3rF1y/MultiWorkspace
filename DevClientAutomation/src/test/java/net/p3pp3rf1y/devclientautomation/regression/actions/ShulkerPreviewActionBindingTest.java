package net.p3pp3rf1y.devclientautomation.regression.actions;

import net.p3pp3rf1y.devclientautomation.regression.RegressionActionRegistry;
import org.junit.jupiter.api.Test;

import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ShulkerPreviewActionBindingTest {
	@Test
	void dragBindingIsBoundedAndStrict() {
		var action = new RegressionActionRegistry().require("menu.dragVanillaSlot");
		var bound = RegressionActionTestSupport.bind(action, "{\"source\":10,\"target\":11}");
		var arguments = RegressionActionTestSupport.arguments(bound, DragVanillaMenuSlotAction.Arguments.class);
		assertEquals(Set.of("minecraft:client"), bound.dependencies());
		assertEquals(1, arguments.frames());
		assertTrue(arguments.releaseAtSource());
		assertThrows(IllegalArgumentException.class, () -> RegressionActionTestSupport.bind(action, "{\"source\":10,\"target\":10}"));
		assertThrows(IllegalArgumentException.class, () -> RegressionActionTestSupport.bind(action, "{\"source\":10,\"target\":11,\"frames\":21}"));
		assertThrows(IllegalArgumentException.class, () -> RegressionActionTestSupport.bind(action, "{\"source\":-1,\"target\":11}"));
		assertThrows(IllegalArgumentException.class, () -> RegressionActionTestSupport.bind(action, "{\"source\":10,\"target\":11,\"extra\":true}"));
		assertThrows(IllegalArgumentException.class, () -> RegressionActionTestSupport.bind(action, "{\"source\":10,\"target\":11,\"releaseAtSource\":1}"));
	}

	@Test
	void previewObservationDoesNotPermitPreviewContentInspection() {
		var action = new RegressionActionRegistry().require("assert.shulkerPreviewState");
		assertEquals(Set.of("minecraft:client", "sophisticatedstorage"),
				RegressionActionTestSupport.bind(action, "{\"slot\":9,\"item\":\"sophisticatedstorage:netherite_shulker_box\"}").dependencies());
		assertThrows(IllegalArgumentException.class,
				() -> RegressionActionTestSupport.bind(action, "{\"slot\":9,\"item\":\"sophisticatedstorage:netherite_shulker_box\",\"markerCount\":7}"));
		assertThrows(IllegalArgumentException.class, () -> RegressionActionTestSupport.bind(action,
				"{\"slot\":9,\"item\":\"sophisticatedstorage:netherite_shulker_box\",\"uuid\":true,\"timeoutTicks\":0}"));
		assertThrows(IllegalArgumentException.class, () -> RegressionActionTestSupport.bind(action, "{\"slot\":9,\"item\":\"bad resource id\"}"));
	}
}
