/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package minicrm.app.apphost;

import java.io.IOException;
import java.sql.SQLException;
import java.util.concurrent.CompletionException;

import org.junit.jupiter.api.Test;
import tripous.Sys;
import tripous.data.Db;
import tripous.data.DbConfig;
import tripous.data.DbConnectionInfo;
import tripous.data.DbServerType;

import static org.junit.jupiter.api.Assertions.*;

/** Verifies failure formatting independently of the JavaFX dialogs. */
class StartupDiagnosticsTest {
    /** A driver can quote individual values without the original property names. */
    @Test
    void unlabeledCredentials() {
        String previous = DbConfig.defaultConnectionName();
        var info = new DbConnectionInfo();
        info.setName("DiagnosticsTest");
        info.setDbServerType(DbServerType.PostgreSql);
        info.setConnectionString("Server=localhost;Database=test;User Id=sample-account;Password=sample-value");
        Db.connections().add(info);
        try {
            DbConfig.setDefaultConnectionName(info.name());
            assertTrue(AppHostStartup.startupMessage(new SQLException("Schema missing")).contains("Schema missing"));
            for (String value : new String[] { "sample-account", "sample-value" }) {
                assertFalse(AppHostStartup.startupMessage(new SQLException("Rejected " + value)).contains(value));
            }
        } finally {
            DbConfig.setDefaultConnectionName(previous);
            Db.connections().remove(info.name());
        }
    }
    /** Sensitive nested messages must not leak through a raw stack trace. */
    @Test
    void nestedFailures() {
        boolean previous = Sys.debugMode();
        try {
            var error = new SQLException("Schema upgrade failed", new IOException("Pwd='synthetic;value'"));
            error.addSuppressed(new IOException("jdbc:postgresql://synthetic:sample@localhost/db"));
            var wrapped = new CompletionException(new CompletionException(error));
            Sys.setDebugMode(false);
            assertEquals("Schema upgrade failed", AppHostStartup.startupMessage(wrapped));
            assertEquals("IOException", AppHostStartup.startupMessage(new IOException()));
            Sys.setDebugMode(true);
            String text = AppHostStartup.startupMessage(wrapped);
            assertTrue(text.contains("Schema upgrade failed"));
            assertTrue(text.contains("StartupDiagnosticsTest.nestedFailures"));
            assertTrue(text.contains("Suppressed: java.io.IOException"));
            assertTrue(text.contains("Caused by: java.io.IOException"));
            assertFalse(text.contains("synthetic"));
        } finally {
            Sys.setDebugMode(previous);
        }
    }
}
