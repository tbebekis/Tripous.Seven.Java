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
import tripous.UserContext;
import tripous.remoteops.*;

import java.io.IOException;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.*;

/** Tests explicit registration and synchronous execution without a network host. */
public class RemoteOperationsTest {
    /** Reports handler identity, trusted context and converted parameters. */
    @RemoteOperationName("Tests.Echo")
    public static class Echo extends RemoteOperation {
        //  ● Execution
        /** Keeps the instance available to verify that repeated requests do not share it. */
        @Override
        public RemoteResponse execute(RemoteRequest request) {
            var response = new RemoteResponse();
            response.setResult("Instance", this);
            response.setResult("Context", userContext());
            response.setResult("Text", getStringParam(request, "Value"));
            return response;
        }
    }

    /** An explicit alias can register an operation without a declared name. */
    public static class Failure extends Ping {
        //  ● Execution
        /** Returns an operation-specific failure with an additional result. */
        @Override
        public RemoteResponse execute(RemoteRequest request) {
            var response = new RemoteResponse();
            response.setIsSuccess(false);
            response.setErrorText("declined");
            response.setResult("Reason", 42);
            return response;
        }
    }

    /** Models checked failures and missing responses. */
    public static class Broken extends RemoteOperation {
        //  ● Execution
        /** Throws a checked exception or violates the non-null response contract. */
        @Override
        public RemoteResponse execute(RemoteRequest request) throws IOException {
            if (request.findParam("Throw") != null) {
                throw new IOException("operation failed");
            }
            return null;
        }
    }

    /** Invalid handler without a public no-argument constructor. */
    public static class PrivateConstructor extends Ping {
        //  ● Construction
        /** Restricts instantiation. */
        private PrivateConstructor() {
        }
    }

    /** Construction can fail independently of registration. */
    public static class BrokenConstructor extends Ping {
        //  ● Construction
        /** Simulates an initialization failure. */
        public BrokenConstructor() {
            throw new IllegalStateException("construction failed");
        }
    }

    /** Invalid open generic handler. */
    public static class Generic<T> extends Ping {
    }

    //  ● Fixtures
    /** Creates a valid request for a registered operation. */
    private static RemoteRequest request(String name) {
        var request = new RemoteRequest();
        request.setId(UUID.randomUUID().toString());
        request.setOperationName(name);
        return request;
    }

    //  ● Registration
    /** Repeated and concurrent initialization publishes a usable Ping. */
    @Test
    void initializesOnce() throws Exception {
        try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            var calls = IntStream.range(0, 32).mapToObj(i -> executor.submit(() -> {
                RemOp.initialize();
                return RemoteOperations.execute(request("pInG")).isSuccess();
            })).toList();
            for (var call : calls) {
                assertTrue(call.get());
            }
        }
        RemOp.initialize();
        assertSame(Ping.class, RemoteOperations.get("Ping"));
    }
    /** Requires a declared annotation or an explicit name and validates the constructor. */
    @Test
    void validatesRegistrations() {
        assertThrows(IllegalArgumentException.class, () -> RemoteOperations.register(Failure.class));
        assertThrows(IllegalArgumentException.class, () -> RemoteOperations.register(" ", Echo.class));
        assertThrows(IllegalArgumentException.class, () -> RemoteOperations.register("Bad", RemoteOperation.class));
        assertThrows(IllegalArgumentException.class, () -> RemoteOperations.register("Bad", PrivateConstructor.class));
        assertThrows(IllegalArgumentException.class, () -> RemoteOperations.register("Bad", Generic.class));
        assertNull(RemoteOperations.find("Bad"));
        assertNull(RemoteOperations.find(null));
        assertThrows(NoSuchElementException.class, () -> RemoteOperations.get("Bad"));
        RemoteOperations.register("Tests.Alias", Echo.class);
        assertThrows(IllegalStateException.class, () -> RemoteOperations.register("TESTS.ALIAS", Ping.class));
        assertSame(Echo.class, RemoteOperations.get("tests.alias"));
    }

    //  ● Execution
    /** Uses only the supplied context and constructs a fresh handler even for a repeated GUID. */
    @Test
    void isolatesExecutions() {
        RemoteOperations.register(Echo.class);
        assertThrows(IllegalStateException.class, () -> RemoteOperations.register(Echo.class));
        var request = request("TESTS.ECHO");
        request.setParam("Value", "  hello  ");
        request.setParam("UserContext", new UserContext(null));
        var context = new UserContext(null, "C1", "S1");
        var first = RemoteOperations.execute(request, context);
        var second = RemoteOperations.execute(request);
        assertTrue(first.isSuccess(), first.errorText());
        assertTrue(second.isSuccess(), second.errorText());
        assertSame(context, first.findResult("Context"));
        assertNull(second.findResult("Context"));
        assertNotSame(first.findResult("Instance"), second.findResult("Instance"));
        assertEquals("hello", first.findResult("Text"));
    }
    /** Supports missing, numeric and Boolean values from direct calls and JSON. */
    @Test
    void readsParameters() {
        var echo = new Echo();
        var request = request("Tests.Param");
        assertEquals("", echo.execute(request).findResult("Text"));
        request.setParam("Value", true);
        assertEquals("True", echo.execute(request).findResult("Text"));
        request.setParam("Value", 9007199254740993L);
        var loaded = Json.deserialize(Json.serialize(request), RemoteRequest.class);
        assertEquals("9007199254740993", echo.execute(loaded).findResult("Text"));
    }
    /** JSON string parameters preserve padding until replaced by a direct value. */
    @Test
    void preservesJsonWhitespace() {
        var echo = new Echo();
        var request = Json.deserialize("{\"Params\":{\"Value\":\"  hello  \"}}", RemoteRequest.class);
        assertEquals("  hello  ", echo.execute(request).findResult("Text"));
        request.params().put("Value", "  changed  ");
        assertEquals("changed", echo.execute(request).findResult("Text"));
        request.setParam("Value", "  hello  ");
        assertEquals("hello", echo.execute(request).findResult("Text"));
    }
    /** Accepts standard GUID formats and rejects malformed IDs before dispatch. */
    @Test
    void validatesRequestId() {
        RemoteOperations.register("Tests.Guid", Ping.class);
        var request = request("Tests.Guid");
        String id = request.id();
        for (String valid : List.of(id, id.replace("-", ""), "{" + id + "}", "(" + id + ")",
                "{0x12345678,0x1234,0xabcd,{0x01,0x02,0x03,0x04,0x05,0x06,0x07,0x08}}")) {
            request.setId(valid);
            assertTrue(RemoteOperations.execute(request).isSuccess(), valid);
        }
        for (String invalid : List.of("", "invalid", "1-2-3-4-5", "{" + id + ")", id + "0")) {
            request.setId(invalid);
            var result = RemoteOperations.execute(request);
            assertFalse(result.isSuccess());
            assertTrue(result.errorText().contains("GUID"));
        }
        request.setId(null);
        assertFalse(RemoteOperations.execute(request).isSuccess());
    }
    /** Keeps declared failures intact and converts dispatcher and handler exceptions to responses. */
    @Test
    void reportsFailures() {
        assertFalse(RemoteOperations.execute(null).isSuccess());
        assertFalse(RemoteOperations.execute(request("Tests.Missing")).isSuccess());
        RemoteOperations.register("Tests.Constructor", BrokenConstructor.class);
        var creation = RemoteOperations.execute(request("Tests.Constructor"));
        assertFalse(creation.isSuccess());
        assertEquals("construction failed", creation.errorText());
        RemoteOperations.register("Tests.Decline", Failure.class);
        var declined = RemoteOperations.execute(request("Tests.Decline"));
        assertFalse(declined.isSuccess());
        assertEquals("declined", declined.errorText());
        assertEquals(42, declined.findResult("Reason"));
        RemoteOperations.register("Tests.Broken", Broken.class);
        var request = request("Tests.Broken");
        var missing = RemoteOperations.execute(request);
        assertFalse(missing.isSuccess());
        assertTrue(missing.errorText().contains("no response"));
        request.setParam("Throw", true);
        var failed = RemoteOperations.execute(request);
        assertFalse(failed.isSuccess());
        assertEquals("operation failed", failed.errorText());
    }
}
