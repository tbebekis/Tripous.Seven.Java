/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.tests;

import org.junit.jupiter.api.Test;
import tripous.Json;
import tripous.remoteops.RemoteClientType;
import tripous.remoteops.RemoteRequest;
import tripous.remoteops.RemoteResponse;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/** Exercises remote contracts without a dispatcher or network transport. */
class RemoteContractsTest {
    //  ● Requests
    /** Preserves the request ID, record ID and explicit null parameters independently. */
    @Test
    void roundTripsRequest() {
        var request = new RemoteRequest();
        assertEquals(RemoteClientType.Unknown, request.clientType());
        request.setId("2b7c8d90-4e51-46a2-9280-3c7d812f6a05");
        request.setOperationName("DataModule.Edit");
        request.setClientType(RemoteClientType.Web);
        request.params().put("ModuleName", "SalesOrder");
        request.setParam("Id", "O1");
        request.setParam("ExpectedRowVersion", null);
        String json = Json.serialize(request);
        var packet = Json.deserialize(json, Map.class);
        assertEquals("Web", packet.get("ClientType"));
        assertEquals(request.id(), packet.get("Id"));
        assertEquals("DataModule.Edit", packet.get("OperationName"));
        assertEquals(request.params(), packet.get("Params"));
        var loaded = Json.deserialize(json, RemoteRequest.class);
        assertEquals(request.id(), loaded.id());
        assertEquals(request.operationName(), loaded.operationName());
        assertEquals(RemoteClientType.Web, loaded.clientType());
        assertEquals("SalesOrder", loaded.findParam("ModuleName"));
        assertEquals("O1", loaded.findParam("Id"));
        assertNull(loaded.findParam("id"));
        assertTrue(loaded.params().containsKey("ExpectedRowVersion"));
    }
    /** Missing fields retain defaults and an explicitly null map is recreated on write. */
    @Test
    void handlesMissingParameters() {
        var request = Json.deserialize("{}", RemoteRequest.class);
        assertEquals(RemoteClientType.Unknown, request.clientType());
        assertTrue(request.params().isEmpty());
        request = Json.deserialize("{\"Params\":null}", RemoteRequest.class);
        assertNull(request.params());
        assertNull(request.findParam("Missing"));
        request.setParam("Value", 1);
        request.setParam("Value", 2);
        assertEquals(2, request.params().get("Value"));
    }
    /** Uses stable C# client codes for input and names for output. */
    @Test
    void readsClientTypes() {
        var types = List.of(RemoteClientType.Unknown, RemoteClientType.Desktop, RemoteClientType.Mobile,
                RemoteClientType.Web, RemoteClientType.Wasm);
        for (int i = 0; i < types.size(); i++) {
            var request = Json.deserialize("{\"ClientType\":" + i + "}", RemoteRequest.class);
            assertEquals(types.get(i), request.clientType());
            assertEquals(types.get(i).name(), Json.deserialize(Json.serialize(request), Map.class).get("ClientType"));
        }
        assertThrows(RuntimeException.class, () -> Json.deserialize("{\"ClientType\":null}", RemoteRequest.class));
        assertThrows(RuntimeException.class, () -> Json.deserialize("{\"ClientType\":\"Other\"}", RemoteRequest.class));
    }

    //  ● Responses
    /** Preserves nulls, nested values and the original typed result when creating a packet. */
    @Test
    void createsFlatResponseSnapshot() {
        var response = new RemoteResponse();
        var data = new ArrayList<>(List.of("One", "Two"));
        response.setResult("Data", data);
        response.setResult("HTML", "<p>Example</p>");
        response.setResult("Optional", null);
        assertSame(data, response.findResult("Data"));
        assertNull(response.findResult("Missing"));
        assertFalse(response.containsKey("data"));
        assertTrue(response.containsKey("Optional"));
        var packet = response.toJsonObject();
        data.clear();
        var loaded = Json.deserialize(Json.serialize(packet), Map.class);
        assertEquals(5, loaded.size());
        assertEquals(true, loaded.get("IsSuccess"));
        assertTrue(loaded.containsKey("ErrorText"));
        assertNull(loaded.get("ErrorText"));
        assertEquals(List.of("One", "Two"), loaded.get("Data"));
        assertEquals("<p>Example</p>", loaded.get("HTML"));
        assertTrue(loaded.containsKey("Optional"));
        assertNull(loaded.get("Optional"));
    }
    /** Keeps operation failure separate from the outcome of database changes. */
    @Test
    void protectsStatusFields() {
        var response = new RemoteResponse();
        for (String name : List.of("IsSuccess", "ISSUCCESS", "ErrorText", "errorText")) {
            assertThrows(IllegalArgumentException.class, () -> response.setResult(name, "invalid"));
        }
        response.setIsSuccess(false);
        response.setErrorText("Reload failed.");
        response.setResult("Id", "O1");
        response.setResult("TableSetResultStatus", "AfterCommitFailed");
        assertEquals(Map.of("IsSuccess", false, "ErrorText", "Reload failed.", "Id", "O1",
                "TableSetResultStatus", "AfterCommitFailed"), response.toJsonObject());
    }
}
