/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package minicrm.webapi;

import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.concurrent.TimeUnit;

import minicrm.lib.WebApiUserSessions;
import org.springframework.context.event.ContextClosedEvent;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import tripous.logging.Logger;

/** Removes expired and revoked sessions from the installed Mini CRM database. */
@Component
final class SessionCleanupWorker {
    private static final int BATCH_SIZE = 100;
    private final AppDb database;
    private volatile boolean stopping;

    //  ● Construction
    /** Retains the host database so installation can complete after startup. */
    SessionCleanupWorker(AppDb database) {
        this.database = database;
    }

    //  ● Cleanup
    /** Stops between batches when the application closes. */
    @EventListener(ContextClosedEvent.class)
    void stop() {
        stopping = true;
    }
    /** Uses one UTC cutoff per hourly run. A failed batch is retried on the next tick. */
    @Scheduled(initialDelay = 1, fixedRate = 1, timeUnit = TimeUnit.HOURS)
    void cleanUp() {
        if (stopping || Thread.currentThread().isInterrupted())
            return;
        try {
            var connection = database.getReadyConnection();
            if (connection == null)
                return;
            var sessions = new WebApiUserSessions(connection);
            var now = LocalDateTime.now(ZoneOffset.UTC);
            while (!stopping && !Thread.currentThread().isInterrupted()) {
                if (sessions.deleteInactiveBatch(now, BATCH_SIZE) < BATCH_SIZE)
                    break;
            }
        } catch (Exception failure) {
            if (!stopping && !Thread.currentThread().isInterrupted())
                Logger.error(AppHost.NAME, "SessionCleanup", failure);
        }
    }
}
