package net.p3pp3rf1y.devclientautomation.regression.actions;

import net.minecraft.network.chat.Component;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class RegressionPeerDiagnosticsTest {
	@Test
	void retainsOnlyStockStatusTranslationKeys() {
		assertEquals("connect.authorizing", RegressionPeer.safeConnectStatus(Component.translatable("connect.authorizing", "do not log")));
		assertEquals("unclassified", RegressionPeer.safeConnectStatus(Component.translatable("connect.unknown\nforged line")));
		assertEquals("unclassified", RegressionPeer.safeConnectStatus(Component.literal("connect.joining")));
	}

	@Test
	void omitsDisconnectProseAndUnrecognizedNestedKeys() {
		assertEquals("disconnect.loginFailedInfo:disconnect.loginFailedInfo.invalidSession", RegressionPeer.safeDisconnectReason(
				Component.translatable("disconnect.loginFailedInfo", Component.translatable("disconnect.loginFailedInfo.invalidSession", "do not log"))));
		assertEquals("disconnect.loginFailedInfo",
				RegressionPeer.safeDisconnectReason(Component.translatable("disconnect.loginFailedInfo", "do not log\nforged line")));
		assertEquals("disconnect.genericReason", RegressionPeer
				.safeDisconnectReason(Component.translatable("disconnect.genericReason", Component.translatable("disconnect.unknown\nforged line"))));
		assertEquals("unclassified", RegressionPeer.safeDisconnectReason(Component.literal("do not log")));
	}
}
