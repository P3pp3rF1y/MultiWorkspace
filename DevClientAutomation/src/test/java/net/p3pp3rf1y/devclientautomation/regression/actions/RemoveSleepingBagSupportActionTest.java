package net.p3pp3rf1y.devclientautomation.regression.actions;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class RemoveSleepingBagSupportActionTest {
	@Test
	void bindDefaultsToHead() {
		RemoveSleepingBagSupportAction action = new RemoveSleepingBagSupportAction();

		RemoveSleepingBagSupportAction.Arguments defaults = RegressionActionTestSupport.arguments(RegressionActionTestSupport.bind(action, "{}"),
				RemoveSleepingBagSupportAction.Arguments.class);

		assertEquals("head", defaults.part());
		RegressionActionTestSupport.assertMetadata(action, "world.removeSleepingBagSupport", Set.of("minecraft:client", "sophisticatedbackpacks"));
	}

	@ParameterizedTest
	@ValueSource(strings = {"head", "foot"})
	void bindAcceptsEitherExplicitHalf(String part) {
		RemoveSleepingBagSupportAction action = new RemoveSleepingBagSupportAction();

		RemoveSleepingBagSupportAction.Arguments arguments = RegressionActionTestSupport
				.arguments(RegressionActionTestSupport.bind(action, "{\"part\":\"" + part + "\"}"), RemoveSleepingBagSupportAction.Arguments.class);

		assertEquals(part, arguments.part());
	}

	@ParameterizedTest
	@ValueSource(strings = {"{\"part\":\"both\"}", "{\"part\":true}", "{\"part\":1}", "{\"offset\":[0,-1,0]}"})
	void bindRejectsInvalidHalfAndUnknownArguments(String json) {
		RemoveSleepingBagSupportAction action = new RemoveSleepingBagSupportAction();

		assertThrows(IllegalArgumentException.class, () -> RegressionActionTestSupport.bind(action, json));
	}
}
