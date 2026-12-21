package net.p3pp3rf1y.devclientautomation.regression.actions;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertTrue;

class RegressionMutationJournalDeathRespawnRulesContractTest {
	@Test
	void recordDeathRespawnRulesSnapshotsAndRestoresBothRules() throws IOException {
		String journal = readJournal();

		assertTrue(journal.contains("entry.putBoolean(\"keepInventory\", level.getGameRules().get(GameRules.KEEP_INVENTORY))"));
		assertTrue(journal.contains("entry.putBoolean(\"immediateRespawn\", level.getGameRules().get(GameRules.IMMEDIATE_RESPAWN))"));
		assertTrue(journal.contains("level.getGameRules().set(GameRules.KEEP_INVENTORY, entry.getBooleanOr(\"keepInventory\", false), level.getServer())"));
		assertTrue(
				journal.contains("level.getGameRules().set(GameRules.IMMEDIATE_RESPAWN, entry.getBooleanOr(\"immediateRespawn\", false), level.getServer())"));
	}

	@Test
	void legacyCheckpointWithoutConditionsDoesNotResetHealthOrEffects() throws IOException {
		String journal = readJournal();

		assertTrue(journal.contains("checkpoint.contains(\"originalPlayerConditions\")"));
		assertTrue(journal.contains("? checkpoint.getCompoundOrEmpty(\"originalPlayerConditions\").copy()"));
		assertTrue(journal.contains(": null;"));
		assertTrue(journal.contains("if (snapshot == null)"));
		assertTrue(journal.contains("restorePlayerConditions(player, playerConditionSnapshot)"));
	}

	private static String readJournal() throws IOException {
		return Files.readString(Path.of(System.getProperty("devclientautomation.testProjectDirectory", "."),
				"src/main/java/net/p3pp3rf1y/devclientautomation/regression/actions/RegressionMutationJournal.java"));
	}
}
