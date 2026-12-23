/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.tests;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.Isolated;
import tripous.Broadcaster;
import tripous.BroadcasterArgs;
import tripous.BroadcasterListener;
import tripous.IBroadcasterListener;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BiConsumer;

import static org.junit.jupiter.api.Assertions.*;

/** Exercises shared application subscriptions without overlapping other test classes. */
@Isolated
class BroadcasterTest {
    private final List<IBroadcasterListener> subscriptions = new ArrayList<>();
    private final boolean originalActive = Broadcaster.active();
    private final boolean originalForwarding = BroadcasterListener.active();

    /** Records incoming messages and forwards them to local subscribers. */
    private static final class Forwarder extends BroadcasterListener {
        private int received;
        private boolean disposed;

        //  ● Notifications
        /** Counts direct delivery before forwarding. */
        @Override
        public void processBroadcasterMessage(BroadcasterArgs args) {
            received++;
            onMessage(args);
        }
        /** Allows tests to change eligibility without unregistering. */
        @Override
        public boolean isDisposed() {
            return disposed;
        }
    }

    //  ● Test subscriptions
    /** Retains the exact listener for cleanup. */
    private void subscribe(IBroadcasterListener listener) {
        subscriptions.add(listener);
        Broadcaster.add(listener);
    }
    /** Restores the process-wide switches and removes only test listeners. */
    @AfterEach
    void restore() {
        subscriptions.forEach(Broadcaster::remove);
        Broadcaster.setActive(originalActive);
        BroadcasterListener.setActive(originalForwarding);
    }

    //  ● Synchronous delivery
    /** Each omitted dictionary is a distinct, mutable map. */
    @Test
    void argumentDefaults() {
        var args = new BroadcasterArgs(null);
        assertEquals("", args.eventName());
        assertNull(args.sender());
        args.params().put("Id", null);
        assertTrue(new BroadcasterArgs("Saved", this).params().isEmpty());
        assertTrue(args.params().containsKey("Id"));
    }
    /** Delivers the same message on the caller thread in registration order. */
    @Test
    void sendsSharedArgumentsOnce() {
        var caller = Thread.currentThread();
        var params = new HashMap<String, Object>();
        var deliveries = new ArrayList<BroadcasterArgs>();
        IBroadcasterListener first = args -> {
            assertSame(caller, Thread.currentThread());
            assertSame(this, args.sender());
            assertEquals("DataModule.Saved", args.eventName());
            assertSame(params, args.params());
            args.params().put("Id", 42);
            deliveries.add(args);
        };
        Broadcaster.add(null);
        Broadcaster.remove(null);
        subscribe(first);
        Broadcaster.add(first);
        subscribe(args -> {
            assertEquals(42, args.params().get("Id"));
            deliveries.add(args);
        });
        Broadcaster.send("DataModule.Saved", this, params);
        assertEquals(2, deliveries.size());
        assertSame(deliveries.getFirst(), deliveries.getLast());
    }
    /** Subscription changes apply to the next snapshot. */
    @Test
    void changesDuringDispatch() {
        var calls = new ArrayList<String>();
        IBroadcasterListener second = args -> calls.add("second");
        IBroadcasterListener third = args -> calls.add("third");
        subscribe(args -> {
            calls.add("first");
            Broadcaster.remove(second);
            subscribe(third);
        });
        subscribe(second);
        Broadcaster.send("A", null);
        Broadcaster.send("B", null);
        assertEquals(List.of("first", "second", "first", "third"), calls);
    }
    /** The first failing synchronous callback aborts delivery and retains its exception. */
    @Test
    void synchronousFailure() {
        var error = new IllegalStateException("Stopped");
        subscribe(args -> { throw error; });
        subscribe(args -> fail("Unexpected delivery"));
        assertSame(error, assertThrows(IllegalStateException.class, () -> Broadcaster.send("A", this)));
    }

    //  ● Listener lifecycle
    /** Construction is passive, registration is idempotent and close allows later registration. */
    @Test
    void explicitRegistration() {
        var listener = new Forwarder();
        try (listener) {
            Broadcaster.send("Before", null);
            assertEquals(0, listener.received);
            listener.register();
            listener.register();
            Broadcaster.send("Registered", null);
            listener.unregister();
            Broadcaster.send("Removed", null);
            assertEquals(1, listener.received);
            listener.register();
            Broadcaster.send("Again", null);
        }
        Broadcaster.send("Closed", null);
        assertEquals(2, listener.received);
    }
    /** Both the sender and disposed listeners are skipped during synchronous delivery. */
    @Test
    void skipsIneligibleListeners() {
        try (var first = new Forwarder(); var second = new Forwarder()) {
            first.register();
            second.register();
            second.disposed = true;
            Broadcaster.send("A", first);
            assertEquals(0, first.received);
            assertEquals(0, second.received);
            second.disposed = false;
            Broadcaster.send("B", first);
            assertEquals(1, second.received);
        }
    }
    /** The global switch controls delivery and the listener switch controls only forwarding. */
    @Test
    void independentSwitches() {
        assertTrue(Broadcaster.active());
        assertTrue(BroadcasterListener.active());
        try (var listener = new Forwarder()) {
            var events = new ArrayList<String>();
            BiConsumer<BroadcasterListener, BroadcasterArgs> handler = (source, args) -> {
                assertSame(listener, source);
                assertSame(this, args.sender());
                events.add(args.eventName());
            };
            listener.addMessageListener(handler);
            listener.register();
            Broadcaster.setActive(false);
            Broadcaster.send("Disabled", this);
            Broadcaster.setActive(true);
            BroadcasterListener.setActive(false);
            Broadcaster.send("Direct", this);
            BroadcasterListener.setActive(true);
            Broadcaster.send("Forwarded", this);
            listener.removeMessageListener(handler);
            Broadcaster.send("Removed", this);
            assertEquals(3, listener.received);
            assertEquals(List.of("Forwarded"), events);
        }
    }

    //  ● Concurrent delivery
    /** The global switch prevents scheduling, including eligibility checks. */
    @Test
    void disabledPost() {
        var checks = new AtomicInteger();
        subscribe(new IBroadcasterListener() {
            /** Counts eligibility checks before the broadcaster starts a thread. */
            @Override
            public boolean isDisposed() {
                checks.incrementAndGet();
                return true;
            }
            /** Disposed listeners cannot receive messages. */
            @Override
            public void processBroadcasterMessage(BroadcasterArgs args) {
                fail("Unexpected delivery");
            }
        });
        Broadcaster.setActive(false);
        Broadcaster.post("Disabled", this);
        assertEquals(0, checks.get());
        Broadcaster.setActive(true);
        Broadcaster.post("Enabled", this);
        assertEquals(1, checks.get());
    }
    /** A blocked recipient cannot hold up the caller or another recipient. */
    @Test
    void postsOnIndependentVirtualThreads() throws Exception {
        var release = new CountDownLatch(1);
        var first = new CompletableFuture<Thread>();
        var second = new CompletableFuture<Thread>();
        var message = new CompletableFuture<BroadcasterArgs>();
        var other = new CompletableFuture<BroadcasterArgs>();
        var params = Map.<String, Object>of("Id", 42);
        subscribe(args -> {
            first.complete(Thread.currentThread());
            try {
                release.await();
                message.complete(args);
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
                message.completeExceptionally(ex);
            }
        });
        subscribe(args -> {
            second.complete(Thread.currentThread());
            other.complete(args);
        });
        try (var pool = Executors.newSingleThreadExecutor()) {
            try {
                pool.submit(() -> Broadcaster.post("Saved", this, params)).get(5, TimeUnit.SECONDS);
                var a = first.get(5, TimeUnit.SECONDS);
                var b = second.get(5, TimeUnit.SECONDS);
                assertTrue(a.isVirtual() && b.isVirtual());
                assertNotSame(a, b);
                assertFalse(message.isDone());
            } finally {
                release.countDown();
            }
        }
        var args = message.get(5, TimeUnit.SECONDS);
        assertSame(args, other.get(5, TimeUnit.SECONDS));
        assertSame(params, args.params());
        assertSame(this, args.sender());
        assertEquals("Saved", args.eventName());
    }
    /** Concurrent additions of the same listener produce one subscription. */
    @Test
    void concurrentRegistration() throws Exception {
        var count = new AtomicInteger();
        IBroadcasterListener listener = args -> count.incrementAndGet();
        subscriptions.add(listener);
        try (var pool = Executors.newVirtualThreadPerTaskExecutor()) {
            for (int i = 0; i < 32; i++) {
                pool.submit(() -> Broadcaster.add(listener));
            }
        }
        Broadcaster.send("A", null);
        assertEquals(1, count.get());
    }
}
