package net.p3pp3rf1y.devclientautomation.regression.actions;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.server.IntegratedServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.MethodSource;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.function.Function;
import java.util.stream.Stream;

import static net.p3pp3rf1y.devclientautomation.regression.actions.RegressionActionProgress.FAILED;
import static net.p3pp3rf1y.devclientautomation.regression.actions.RegressionActionProgress.PASSED;
import static net.p3pp3rf1y.devclientautomation.regression.actions.RegressionActionProgress.WAITING;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class AssertPlayerHealthActionTest {
	@Test
	void firstServerFailureKeepsTheOriginalMinimumContract() {
		Fixture fixture = new Fixture(21);
		fixture.tick(0);
		fixture.complete(20, false);

		RegressionActionProgress progress = fixture.tick(1);

		assertEquals(FAILED, progress);
		assertEquals(RegressionActionFailure.Kind.ASSERTION, fixture.action.failureKind());
		assertEquals("Server player is not alive with required health: minimum 21, health 20.0, deadOrDying false", fixture.action.failure());
	}

	@ParameterizedTest
	@EnumSource(IneligibleHealth.class)
	void tickFailsImmediatelyWhenALaterServerSampleIsIneligible(IneligibleHealth health) {
		Fixture fixture = new Fixture(1);
		fixture.arrangeMismatchedPair();
		fixture.tick(2);
		fixture.complete(health.health, health.dead);

		RegressionActionProgress progress = fixture.tick(3);

		assertEquals(FAILED, progress);
		assertEquals(RegressionActionFailure.Kind.ASSERTION, fixture.action.failureKind());
		assertEquals("Server player is not alive with required health: minimum 1, health " + health.health + ", deadOrDying " + health.dead,
				fixture.action.failure());
	}

	@Test
	void movingHealthPassesOnlyWithAFreshMatchingServerResult() {
		Fixture fixture = new Fixture(1);
		fixture.arrangeMismatchedPair();
		assertEquals(WAITING, fixture.tick(2));
		assertEquals(WAITING, fixture.tick(3));
		assertEquals(2, fixture.submissions);
		fixture.complete(16.5F, false);
		assertEquals(PASSED, fixture.tick(4));
	}

	@Test
	void persistentDivergenceAndAnOldMatchingResultCannotPass() {
		Fixture fixture = new Fixture(1);
		fixture.arrangeMismatchedPair();
		assertEquals(WAITING, fixture.tick(2));
		fixture.clientHealth(5, false); // Only the already consumed server sample matches.
		assertEquals(WAITING, fixture.tick(3));
		fixture.clientHealth(16.5F, false);
		fixture.complete(5, false);
		assertEquals(WAITING, fixture.tick(99));
		assertEquals(FAILED, fixture.tick(100));
		assertTrue(fixture.action.failure().contains("expected 5.0, actual 16.5"));
	}

	@ParameterizedTest
	@EnumSource(IneligibleClient.class)
	void tickDoesNotPassForAnIneligibleClientEvenWhenTheServerHealthMatches(IneligibleClient client) {
		Fixture fixture = new Fixture(2);
		fixture.clientHealth(client.health, client.dead);
		fixture.tick(0);
		fixture.complete(client.serverHealth, false);

		RegressionActionProgress progress = fixture.tick(1);

		assertEquals(WAITING, progress);
		assertEquals(FAILED, fixture.tick(100));
	}

	@Test
	void toleranceRemainsStrict() {
		Fixture fixture = new Fixture(1);
		fixture.clientHealth(5.011F, false);
		assertEquals(WAITING, fixture.tick(0));
		fixture.complete(5, false);
		assertEquals(WAITING, fixture.tick(1));
		fixture.clientHealth(5.009F, false);
		assertEquals(WAITING, fixture.tick(2));
		fixture.complete(5, false);
		assertEquals(PASSED, fixture.tick(3));
	}

	@ParameterizedTest
	@EnumSource(ClientReplacement.class)
	void tickRejectsAReplacementClientPlayer(ClientReplacement identity) {
		Fixture fixture = new Fixture(1);
		fixture.tick(0);
		LocalPlayer replacement = mock(LocalPlayer.class);
		when(replacement.getUUID()).thenReturn(identity == ClientReplacement.SAME_UUID ? fixture.id : UUID.randomUUID());
		when(replacement.level()).thenReturn(fixture.clientWorld);
		when(replacement.getHealth()).thenReturn(5F);
		fixture.minecraft.player = replacement;
		fixture.complete(5, false);
		RegressionActionProgress progress = fixture.tick(1);

		assertEquals(WAITING, progress);
		assertEquals(FAILED, fixture.tick(100));
		assertTrue(fixture.action.failure().contains(identity.failureDetail));
	}

	@Test
	void interruptedClientWorldDiscardsThePendingPairEvenIfTheOriginalReturns() {
		Fixture fixture = new Fixture(1);
		fixture.clientHealth(5, false);
		assertEquals(WAITING, fixture.tick(0));
		fixture.minecraft.level = null;
		assertEquals(WAITING, fixture.tick(1));
		fixture.minecraft.level = fixture.clientWorld;
		fixture.complete(5, false);
		assertEquals(WAITING, fixture.tick(2));
		assertEquals(WAITING, fixture.tick(3));
		fixture.complete(5, false);
		assertEquals(PASSED, fixture.tick(4));
	}

	@ParameterizedTest
	@EnumSource(value = ServerIdentity.class, names = {"REPLACED_PLAYER", "REPLACED_WORLD"})
	void tickRejectsAReplacementServerIdentity(ServerIdentity identity) {
		Fixture fixture = new Fixture(1);
		fixture.arrangeMismatchedPair();
		identity.apply(fixture);
		fixture.tick(2);
		fixture.complete(16.5F, false);

		RegressionActionProgress progress = fixture.tick(3);

		assertEquals(WAITING, progress);
		assertEquals(FAILED, fixture.tick(100));
		assertTrue(fixture.action.failure().contains("Server player or world changed"));
	}

	@ParameterizedTest
	@MethodSource("invalidInitialSamples")
	void tickDoesNotPublishHealthFromAnInvalidInitialServerIdentity(ServerSampleParams params) {
		Fixture fixture = new Fixture(1);
		params.identity.apply(fixture);
		fixture.tick(0);
		Map<String, Object> before = fixture.action.expectedActual();
		fixture.complete(params.health.health, params.health.dead);

		RegressionActionProgress progress = fixture.tick(1);

		assertEquals(WAITING, progress);
		assertSame(before, fixture.action.expectedActual());
		assertEquals(FAILED, fixture.tick(100));
		assertEquals(RegressionActionFailure.Kind.ASSERTION, fixture.action.failureKind());
		assertEquals("Client player health did not synchronize: Server player or world changed while synchronizing health", fixture.action.failure());
		assertSame(before, fixture.action.expectedActual());
	}

	@ParameterizedTest
	@MethodSource("invalidLaterSamples")
	void tickDoesNotPublishHealthFromAReplacementServerIdentity(ServerSampleParams params) {
		Fixture fixture = new Fixture(1);
		fixture.arrangeMismatchedPair();
		params.identity.apply(fixture);
		fixture.tick(2);
		Map<String, Object> before = fixture.action.expectedActual();
		fixture.complete(params.health.health, params.health.dead);

		RegressionActionProgress progress = fixture.tick(3);

		assertEquals(WAITING, progress);
		assertSame(before, fixture.action.expectedActual());
		assertEquals(FAILED, fixture.tick(100));
		assertEquals(RegressionActionFailure.Kind.ASSERTION, fixture.action.failureKind());
		assertEquals("Client player health did not synchronize: Server player or world changed while synchronizing health", fixture.action.failure());
		assertSame(before, fixture.action.expectedActual());
	}

	@Test
	void deadlineIsNotExtendedAndLateCompletionDoesNotPublishEvenOnAnotherTick() {
		Fixture fixture = new Fixture(1);
		fixture.arrangeMismatchedPair();
		assertEquals(WAITING, fixture.tick(95));
		assertEquals(WAITING, fixture.tick(99));
		assertEquals(FAILED, fixture.tick(100));
		Map<String, Object> before = fixture.action.expectedActual();
		String failure = fixture.action.failure();
		fixture.complete(16.5F, false);
		assertSame(before, fixture.action.expectedActual());
		assertEquals(FAILED, fixture.tick(101));
		assertSame(before, fixture.action.expectedActual());
		assertEquals(failure, fixture.action.failure());
		assertEquals(2, fixture.submissions);
	}

	@Test
	void completedMatchingResultCannotPassAtTheDeadline() {
		Fixture fixture = new Fixture(1);
		fixture.clientHealth(5, false);
		assertEquals(WAITING, fixture.tick(0));
		fixture.complete(5, false);
		assertEquals(FAILED, fixture.tick(100));
	}

	@Test
	void infrastructureFailureIsNotConvertedToAssertion() {
		Fixture fixture = new Fixture(1);
		assertEquals(WAITING, fixture.tick(0));
		fixture.pending.completeExceptionally(RegressionActionFailure.infrastructure("server task unavailable"));
		assertEquals(FAILED, fixture.tick(1));
		assertEquals(RegressionActionFailure.Kind.INFRASTRUCTURE, fixture.action.failureKind());
		assertEquals("server task unavailable", fixture.action.failure());
	}

	@Test
	void unexpectedServerExceptionRetainsItsClassification() {
		Fixture fixture = new Fixture(1);
		assertEquals(WAITING, fixture.tick(0));
		fixture.pending.completeExceptionally(new IllegalStateException("server player is unavailable"));
		assertEquals(FAILED, fixture.tick(1));
		assertEquals(RegressionActionFailure.Kind.UNEXPECTED_EXCEPTION, fixture.action.failureKind());
		assertEquals("server player is unavailable", fixture.action.failure());
	}

	private static Stream<ServerSampleParams> invalidInitialSamples() {
		return Stream.of(ServerIdentity.OTHER_SERVER, ServerIdentity.OTHER_DIMENSION, ServerIdentity.OTHER_UUID)
				.flatMap(identity -> Stream.of(IneligibleHealth.values()).map(health -> new ServerSampleParams(identity, health)));
	}

	private static Stream<ServerSampleParams> invalidLaterSamples() {
		return Stream.of(ServerIdentity.REPLACED_PLAYER, ServerIdentity.REPLACED_WORLD)
				.flatMap(identity -> Stream.of(IneligibleHealth.values()).map(health -> new ServerSampleParams(identity, health)));
	}

	private record ServerSampleParams(ServerIdentity identity, IneligibleHealth health) {
	}

	private enum ClientReplacement {
		SAME_UUID("changed"), DIFFERENT_UUID("stale");

		private final String failureDetail;

		ClientReplacement(String failureDetail) {
			this.failureDetail = failureDetail;
		}
	}

	private enum IneligibleHealth {
		DEAD(5, true), BELOW_MINIMUM(0, false);

		private final float health;
		private final boolean dead;

		IneligibleHealth(float health, boolean dead) {
			this.health = health;
			this.dead = dead;
		}
	}

	private enum IneligibleClient {
		DEAD(5, true, 5), BELOW_MINIMUM(1.999F, false, 2);

		private final float health;
		private final boolean dead;
		private final float serverHealth;

		IneligibleClient(float health, boolean dead, float serverHealth) {
			this.health = health;
			this.dead = dead;
			this.serverHealth = serverHealth;
		}
	}

	private enum ServerIdentity {
		OTHER_SERVER, OTHER_DIMENSION, OTHER_UUID, REPLACED_PLAYER, REPLACED_WORLD;

		private void apply(Fixture fixture) {
			switch (this) {
				case OTHER_SERVER -> when(fixture.serverWorld.getServer()).thenReturn(mock(IntegratedServer.class));
				case OTHER_DIMENSION -> when(fixture.serverWorld.dimension()).thenReturn(Level.NETHER);
				case OTHER_UUID -> when(fixture.serverPlayer.getUUID()).thenReturn(UUID.randomUUID());
				case REPLACED_PLAYER -> {
					fixture.serverPlayer = mock(ServerPlayer.class);
					fixture.bindServerPlayer(fixture.serverWorld);
				}
				case REPLACED_WORLD -> fixture.bindServerPlayer(fixture.newServerWorld());
			}
		}
	}

	private static final class Fixture {
		private final UUID id = UUID.randomUUID();
		private final RegressionExecutionContext context = mock(RegressionExecutionContext.class);
		private final Minecraft minecraft = mock(Minecraft.class);
		private final LocalPlayer clientPlayer = mock(LocalPlayer.class);
		private final ClientLevel clientWorld = mock(ClientLevel.class);
		private final IntegratedServer integratedServer = mock(IntegratedServer.class);
		private final ServerLevel serverWorld = newServerWorld();
		private ServerPlayer serverPlayer = mock(ServerPlayer.class);
		private CompletableFuture<Object> pending;
		private Function<ServerPlayer, Object> sampler;
		private final RegressionActionExecution action;
		private int submissions;

		private Fixture(int minimum) {
			minecraft.player = clientPlayer;
			minecraft.level = clientWorld;
			when(context.minecraft()).thenReturn(minecraft);
			when(minecraft.getSingleplayerServer()).thenReturn(integratedServer);
			when(clientWorld.dimension()).thenReturn(Level.OVERWORLD);
			when(clientPlayer.getUUID()).thenReturn(id);
			when(clientPlayer.level()).thenReturn(clientWorld);
			bindServerPlayer(serverWorld);
			doAnswer(call -> {
				if (pending != null && !pending.isDone()) {
					throw new AssertionError("submitted another server read while one was pending");
				}
				submissions++;
				sampler = call.getArgument(0);
				pending = new CompletableFuture<>();
				return pending;
			}).when(context).onServerResult(any());
			action = new AssertPlayerHealthAction().start(context, minimum);
		}

		private ServerLevel newServerWorld() {
			ServerLevel world = mock(ServerLevel.class);
			when(world.dimension()).thenReturn(Level.OVERWORLD);
			when(world.getServer()).thenReturn(integratedServer);
			return world;
		}

		private void bindServerPlayer(ServerLevel world) {
			when(serverPlayer.getUUID()).thenReturn(id);
			when(serverPlayer.level()).thenReturn(world);
		}

		private void arrangeMismatchedPair() {
			clientHealth(16.5F, false);
			tick(0);
			complete(5, false);
			tick(1);
		}

		private RegressionActionProgress tick(int tick) {
			when(context.coordinatorTicks()).thenReturn(tick);
			return action.tick();
		}

		private void clientHealth(float health, boolean dead) {
			when(clientPlayer.getHealth()).thenReturn(health);
			when(clientPlayer.isDeadOrDying()).thenReturn(dead);
		}

		private void complete(float health, boolean dead) {
			when(serverPlayer.getHealth()).thenReturn(health);
			when(serverPlayer.isDeadOrDying()).thenReturn(dead);
			pending.complete(sampler.apply(serverPlayer));
		}
	}
}
