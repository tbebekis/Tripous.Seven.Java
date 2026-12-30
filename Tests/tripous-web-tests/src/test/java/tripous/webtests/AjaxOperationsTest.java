/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.webtests;

import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.stream.IntStream;

import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import tripous.AppUser;
import tripous.Json;
import tripous.UserContext;
import tripous.remoteops.RemoteRequest;
import tripous.remoteops.RemoteResponse;
import tripous.webdesk.AjaxOperation;
import tripous.webdesk.AjaxOperationAttribute;
import tripous.webdesk.AjaxOperationContext;
import tripous.webdesk.AjaxOperations;

import static org.junit.jupiter.api.Assertions.*;

/** Exercises the WebDesk dispatcher independently of routing and authentication. */
public class AjaxOperationsTest {
    //  ● Fixture
    /** Makes an operation request without applying the HTTP controller's defaults. */
    private static RemoteRequest request(String name) {
        var request = new RemoteRequest();
        request.setOperationName(name);
        return request;
    }
    /** Supplies a unique user and a controller that echoes its model. */
    private static AjaxOperationContext context(String name) {
        var controller = new FragmentController((view, model, data) -> model.toString());
        return new AjaxOperationContext(controller, new UserContext(AppUser.builder().userName(name).build()));
    }

    /** Tracks per-instance execution and exposes the exact dispatch inputs. */
    @AjaxOperationAttribute("App.Read")
    @AjaxOperationAttribute("App.Show")
    public static class Read extends AjaxOperation {
        private int calls;

        /** Reports request data through the ordinary remote response. */
        @Override
        public RemoteResponse execute(RemoteRequest request, AjaxOperationContext context) {
            var response = new RemoteResponse();
            response.setResult("Calls", ++calls);
            response.setResult("Operation", request.operationName());
            response.setResult("Text", getStringParam(request, "Text"));
            response.setResult("User", context.controller().viewToString("user", context.userContext().currentUser().userName()));
            return response;
        }
    }

    /** Requires a host service supplied through constructor injection. */
    @AjaxOperationAttribute("App.Read")
    public static class Injected extends AjaxOperation {
        private final AppUser service;

        //  ● Construction
        /** Receives the service registered by this test application. */
        public Injected(AppUser service) {
            this.service = service;
        }

        //  ● Execution
        /** Exposes instance identity for the lifetime check. */
        @Override
        public RemoteResponse execute(RemoteRequest request, AjaxOperationContext context) {
            var response = new RemoteResponse();
            response.setResult("Service", service);
            response.setResult("Instance", this);
            return response;
        }
    }

    /** Declares no names of its own. */
    public static class Undeclared extends Read {
    }

    /** Conflicts with an existing registry entry after a valid first name. */
    @AjaxOperationAttribute("App.First")
    @AjaxOperationAttribute("app.read")
    public static class Conflict extends Read {
    }

    /** Repeats one name with different casing. */
    @AjaxOperationAttribute("App.New")
    @AjaxOperationAttribute("APP.NEW")
    public static class Repeated extends Read {
    }

    /** Declares an invalid alias. */
    @AjaxOperationAttribute(" ")
    public static class Blank extends Read {
    }

    /** Represents a denial that the HTTP layer must handle. */
    @AjaxOperationAttribute("App.Denied")
    public static class Denied extends AjaxOperation {
        /** Propagates an access failure. */
        @Override
        public RemoteResponse execute(RemoteRequest request, AjaxOperationContext context) {
            throw new SecurityException("Denied");
        }
    }

    /** Fails on activation to check that the original exception reaches the controller. */
    @AjaxOperationAttribute("App.Failed")
    public static class Failed extends Read {
        //  ● Construction
        /** Simulates an unavailable service. */
        public Failed() {
            throw new IllegalStateException("Service unavailable");
        }
    }

    //  ● Registration
    /** A failed registration leaves all earlier mappings intact and adds no aliases. */
    @Test
    void rejectsConflictsAtomically() throws Exception {
        var registry = new AjaxOperations();
        registry.register(Read.class);
        assertThrows(IllegalStateException.class, () -> registry.register(Conflict.class));
        assertThrows(IllegalStateException.class, () -> registry.register(Repeated.class));
        var context = context("Alex");
        assertNull(registry.execute(request("App.First"), context));
        assertNull(registry.execute(request("App.New"), context));
        assertNotNull(registry.execute(request("APP.Read"), context));
    }
    /** Checks explicit registration rules before any request runs. */
    @Test
    void rejectsInvalidDeclarations() {
        var registry = new AjaxOperations();
        assertThrows(IllegalArgumentException.class, () -> registry.register(AjaxOperation.class));
        assertThrows(IllegalArgumentException.class, () -> registry.register(Undeclared.class));
        assertThrows(IllegalArgumentException.class, () -> registry.register(Blank.class));
        assertThrows(IllegalArgumentException.class, () -> registry.register(Injected.class));
    }
    /** Independent hosts can bind the same operation name to different classes. */
    @Test
    void resolvesSpringDependenciesPerCall() throws Exception {
        var local = new AjaxOperations();
        local.register(Read.class);
        var context = context("Alex");
        try (var spring = new AnnotationConfigApplicationContext()) {
            var service = AppUser.builder().userName("Service").build();
            spring.registerBean(AppUser.class, () -> service);
            spring.refresh();
            var remote = new AjaxOperations(spring.getAutowireCapableBeanFactory()::createBean);
            remote.register(Injected.class);
            var first = remote.execute(request("App.Read"), context);
            var second = remote.execute(request("App.Read"), context);
            assertSame(service, first.findResult("Service"));
            assertNotNull(second.findResult("Instance"));
            assertNotSame(first.findResult("Instance"), second.findResult("Instance"));
            assertNull(remote.execute(request("App.Show"), context));
            assertEquals("Alex", local.execute(request("App.Read"), context).findResult("User"));
        }
    }

    //  ● Dispatch
    /** Matches aliases without rewriting the operation name or normalizing JSON strings. */
    @Test
    void preservesStringParameters() throws Exception {
        var registry = new AjaxOperations();
        registry.register(Read.class);
        var context = context("Ana");
        var request = Json.deserialize("""
                {"OperationName":"app.SHOW","Params":{"Text":"  Αθήνα  "}}
                """, RemoteRequest.class);
        var result = registry.execute(request, context);
        assertEquals("app.SHOW", result.findResult("Operation"));
        assertEquals("  Αθήνα  ", result.findResult("Text"));
        request.setParam("Text", 12);
        assertNull(registry.execute(request, context).findResult("Text"));
        request.setParams(null);
        assertNull(registry.execute(request, context).findResult("Text"));
    }
    /** Keeps unknown operations distinct from authorization failures. */
    @Test
    void propagatesDenials() throws Exception {
        var registry = new AjaxOperations();
        registry.register(Denied.class);
        var context = context("Ana");
        assertNull(registry.execute(request("Unknown"), context));
        assertThrows(SecurityException.class, () -> registry.execute(request("App.Denied"), context));
    }
    /** Constructor failures occur on execution and preserve the original exception. */
    @Test
    void delaysConstruction() {
        var registry = new AjaxOperations();
        registry.register(Failed.class);
        var failure = assertThrows(IllegalStateException.class,
                () -> registry.execute(request("App.Failed"), context("Ana")));
        assertEquals("Service unavailable", failure.getMessage());
    }
    /** Every dispatch uses its own operation and the supplied user. */
    @Test
    void isolatesConcurrentCalls() throws Exception {
        var registry = new AjaxOperations();
        registry.register(Read.class);
        try (var pool = Executors.newFixedThreadPool(4)) {
            var results = IntStream.range(0, 20).mapToObj(index -> pool.submit(() ->
                    registry.execute(request("App.Read"), context("User" + index)))).toList();
            for (int i = 0; i < results.size(); i++) {
                var response = results.get(i).get(5, TimeUnit.SECONDS);
                assertEquals(1, response.findResult("Calls"));
                assertEquals("User" + i, response.findResult("User"));
            }
        }
    }
}
