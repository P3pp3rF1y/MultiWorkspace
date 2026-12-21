package net.p3pp3rf1y.devclientautomation.regression.actions;

import org.junit.jupiter.api.Test;

import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;

class NoResultsSearchRestorationTest {
	@Test
	void directSuccessRestoresWidgetThenMemoryAndLaterCleanupDoesNotRepeatIt() {
		RegressionExecutionContext context = new RegressionExecutionContext("success", Map.of());
		AtomicReference<String> memory = new AtomicReference<>("test phrase");
		AtomicReference<String> widget = new AtomicReference<>("test phrase");
		var restoration = new AssertNoResultsRecolorAction.SearchRestoration(() -> true, () -> {
			widget.set("original widget");
			memory.set(widget.get()); // Model the real search responder's write to shared memory.
		}, () -> memory.set("original remembered"));
		context.registerClientRestoration("search", restoration);

		restoration.run();
		assertEquals("original widget", widget.get());
		assertEquals("original remembered", memory.get());

		memory.set("later menu phrase");
		context.cleanupClientState();
		assertEquals("later menu phrase", memory.get());
	}

	@Test
	void terminalCleanupRestoresSharedMemoryAfterEarlierSettingsCleanupClosesMenu() {
		RegressionExecutionContext context = new RegressionExecutionContext("terminal", Map.of());
		AtomicBoolean originalScreenOpen = new AtomicBoolean(true);
		AtomicReference<String> memory = new AtomicReference<>("test phrase");
		AtomicReference<String> widget = new AtomicReference<>("test phrase");
		context.registerClientRestoration("settings", () -> originalScreenOpen.set(false));
		context.registerClientRestoration("search", new AssertNoResultsRecolorAction.SearchRestoration(originalScreenOpen::get,
				() -> widget.set("original widget"), () -> memory.set("original remembered")));

		context.cleanupClientState();

		assertEquals("test phrase", widget.get());
		assertEquals("original remembered", memory.get());
	}
}
