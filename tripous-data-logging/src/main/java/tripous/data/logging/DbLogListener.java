/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.data.logging;

import tripous.UserLevel;
import tripous.data.DataRow;
import tripous.data.ModuleDef;
import tripous.data.SysLogDataModule;
import tripous.data.SystemDefs;
import tripous.logging.LogEntry;
import tripous.logging.LogListener;
import tripous.logging.LogRecord;

import java.sql.SQLException;
import java.time.ZoneOffset;
import java.util.Objects;

/**
 * Writes entries to the system log on the logger worker.
 * Call register() once the target connection and system schema are available.
 */
public class DbLogListener extends LogListener {
    private final ModuleDef definition;

    //  ● Row mapping
    /** Uses the same UTC instant for the timestamp and its searchable date parts. */
    private static void fillRow(DataRow row, LogEntry entry) {
        var date = entry.timeStamp().atOffset(ZoneOffset.UTC).toLocalDate();
        row.set("Id", entry.id());
        row.set("LogYear", date.getYear());
        row.set("LogMonth", date.getMonthValue());
        row.set("LogDayOfMonth", date.getDayOfMonth());
        row.set("LogTime", entry.timeStampText());
        row.set("LogUser", Objects.requireNonNullElse(entry.user(), ""));
        row.set("LogHost", entry.host());
        row.set("LogLevel", entry.levelText());
        row.set("LogSource", entry.source());
        row.set("LogScope", entry.scopeId());
        row.set("LogEventId", entry.eventId());
        row.set("LogMessage", new LogRecord(entry).messageFull());
    }

    //  ● Construction
    /** Creates an unregistered listener for the default connection. */
    public DbLogListener() {
        this(null);
    }
    /** Creates a private writer definition without changing access to the registered reader. */
    public DbLogListener(String connectionName) {
        super(false);
        definition = SystemDefs.createSysLogModule(connectionName);
        definition.setSecurityLevel(UserLevel.None);
    }

    //  ● Delivery
    /** Writes one entry in its own transaction and lets the logger handle delivery failures. */
    @Override
    public void processLog(LogEntry entry) throws SQLException {
        Objects.requireNonNull(entry, "entry");
        try (var module = new SysLogDataModule()) {
            module.initialize(definition);
            module.append(row -> fillRow(row, entry));
        }
    }
}
