/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.remoteops;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;

import static org.junit.jupiter.api.Assertions.*;

/** Exercises the package-private batch used by RemOp without resetting the shared registry. */
class RemoteRegistrationTest {
    /** First entry in a batch that will fail. */
    @RemoteOperationName("Batch.First")
    public static class First extends Ping {
    }

    /** Conflicts with an existing alias. */
    @RemoteOperationName("Batch.Last")
    public static class Last extends Ping {
    }

    /** Conflicts with the first entry within a batch. */
    @RemoteOperationName("BATCH.FIRST")
    public static class Duplicate extends Ping {
    }

    /** Independent entry for a race between two writers. */
    @RemoteOperationName("Race.First")
    public static class RaceFirst extends Ping {
    }

    /** Last entry for a race between two writers. */
    @RemoteOperationName("Race.Last")
    public static class RaceLast extends Ping {
    }

    //  ● Atomicity
    /** Preserves existing entries and rejects a conflicting batch without leaking a prefix. */
    @Test
    void rejectsLateConflict() {
        RemoteOperations.register("BATCH.LAST", Ping.class);
        assertThrows(IllegalStateException.class, () -> RemoteOperations.registerAll(List.of(First.class, Last.class)));
        assertNull(RemoteOperations.find("Batch.First"));
        assertSame(Ping.class, RemoteOperations.get("Batch.Last"));
    }
    /** Rejects duplicate names and missing annotations before publishing any entry. */
    @Test
    void rejectsInvalidBatch() {
        assertThrows(IllegalStateException.class, () -> RemoteOperations.registerAll(List.of(First.class, Duplicate.class)));
        assertThrows(IllegalArgumentException.class, () -> RemoteOperations.registerAll(List.of(First.class, Unnamed.class)));
        assertNull(RemoteOperations.find("Batch.First"));
    }
    /** The winning writer determines whether both batch entries or only the alias are visible. */
    @Test
    void serializesCompetingRegistrations() throws Exception {
        var start = new CountDownLatch(1);
        try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            var batch = executor.submit(() -> {
                start.await();
                try {
                    RemoteOperations.registerAll(List.of(RaceFirst.class, RaceLast.class));
                    return true;
                } catch (IllegalStateException conflict) {
                    return false;
                }
            });
            var alias = executor.submit(() -> {
                start.await();
                try {
                    RemoteOperations.register("RACE.LAST", Ping.class);
                    return true;
                } catch (IllegalStateException conflict) {
                    return false;
                }
            });
            start.countDown();
            boolean registered = batch.get();
            assertNotEquals(registered, alias.get());
            assertSame(registered ? RaceFirst.class : null, RemoteOperations.find("Race.First"));
            assertSame(registered ? RaceLast.class : Ping.class, RemoteOperations.get("Race.Last"));
        }
    }

    /** An inherited operation does not inherit the registration name. */
    public static class Unnamed extends Ping {
    }
}
