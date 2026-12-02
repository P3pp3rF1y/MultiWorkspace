package net.p3pp3rf1y.devclientautomation.bridge;

import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.concurrent.CompletableFuture;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AutomationRuntimeTest {
	@Test
	void waitForTaskReturnsCompletedResult() {
		CompletableFuture<String> future = CompletableFuture.completedFuture("loaded");

		String result = AutomationRuntime.waitForTask(future, Duration.ofSeconds(10), "client");

		assertEquals("loaded", result);
	}

	@Test
	void waitForTaskUsesTheExplicitDeadline() {
		IllegalStateException exception = assertThrows(IllegalStateException.class,
				() -> AutomationRuntime.waitForTask(new CompletableFuture<>(), Duration.ofMillis(1), "client"));

		assertTrue(exception.getMessage().contains("after 1 ms"));
	}

	@Test
	void waitForTaskRetainsTaskFailures() {
		CompletableFuture<String> future = new CompletableFuture<>();
		future.completeExceptionally(new IllegalStateException("world creation failed"));

		IllegalStateException exception = assertThrows(IllegalStateException.class,
				() -> AutomationRuntime.waitForTask(future, Duration.ofSeconds(1), "client"));

		assertTrue(exception.getMessage().contains("world creation failed"));
	}
}
