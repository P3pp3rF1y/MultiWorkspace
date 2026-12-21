package net.p3pp3rf1y.devclientautomation.scenarios.storage;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.core.BlockPos;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LinkedLimitedReloadPositionTest {
	@Test
	void setupResponseCarriesTheActualPositionIntoTheStatusRequest() {
		UUID group = UUID.randomUUID();
		UUID primary = UUID.randomUUID();
		UUID secondary = UUID.randomUUID();
		BlockPos pos = new BlockPos(0, -60, -8);
		JsonObject setup = JsonParser.parseString(StorageLinkedStorageRegression.linkedLimitedReloadSetupResponse(group, primary, secondary, pos))
				.getAsJsonObject();
		assertTrue(setup.get("ok").getAsBoolean());
		assertEquals(primary.toString(), setup.get("primaryEndpointId").getAsString());
		assertEquals(secondary.toString(), setup.get("secondaryEndpointId").getAsString());

		JsonObject payload = new JsonObject();
		payload.add("groupId", setup.get("groupId"));
		payload.add("primaryPos", setup.get("primaryPos"));
		JsonObject request = JsonParser.parseString(payload.toString()).getAsJsonObject();
		assertEquals(group, StorageEndpoints.linkedLimitedReloadGroupId(request));
		assertEquals(pos, StorageEndpoints.linkedLimitedReloadPrimaryPos(request));
	}

	@ParameterizedTest
	@ValueSource(strings = {"{}", "{\"primaryPos\":null}", "{\"primaryPos\":[]}", "{\"primaryPos\":{\"x\":0,\"y\":-60}}",
			"{\"primaryPos\":{\"x\":null,\"y\":-60,\"z\":8}}", "{\"primaryPos\":{\"x\":\"0\",\"y\":-60,\"z\":8}}",
			"{\"primaryPos\":{\"x\":0,\"y\":-60.5,\"z\":8}}", "{\"primaryPos\":{\"x\":0,\"y\":-60,\"z\":2147483648}}"})
	void rejectsMissingOrMalformedCoordinates(String body) {
		assertThrows(IllegalArgumentException.class, () -> StorageEndpoints.linkedLimitedReloadPrimaryPos(JsonParser.parseString(body).getAsJsonObject()));
	}

	@ParameterizedTest
	@ValueSource(strings = {"{}", "{\"groupId\":null}", "{\"groupId\":7}", "{\"groupId\":\"1-1-1-1-1\"}"})
	void rejectsMissingOrMalformedGroupId(String body) {
		assertThrows(IllegalArgumentException.class, () -> StorageEndpoints.linkedLimitedReloadGroupId(JsonParser.parseString(body).getAsJsonObject()));
	}
}
