package net.p3pp3rf1y.devclientautomation.scenarios.backpacks;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;

class StrictCuriosRequestTest {
	@Test
	void acceptsOnlyExplicitBooleanOptIn() {
		assertDoesNotThrow(() -> BackpackAccessRegression.requireStrictCuriosRequest("{\"strictCuriosRuntime\":true}"));
	}

	@ParameterizedTest
	@ValueSource(strings = {"{}", "{\"strictCuriosRuntime\":false}", "{\"strictCuriosRuntime\":\"true\"}",
			"{\"strictCuriosRuntime\":true,\"strictCuriosRuntime\":true}", "{\"strictCuriosRuntime\":true,\"slot\":\"body\"}",
			"{\"strictCuriosRuntime\":true}{}"})
	void rejectsMalformedOrNonCanonicalRequests(String body) {
		assertThrows(IllegalArgumentException.class, () -> BackpackAccessRegression.requireStrictCuriosRequest(body));
	}
}
