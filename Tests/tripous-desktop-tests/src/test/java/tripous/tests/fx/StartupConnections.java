/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.tests.fx;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;

import tripous.SysConfig;
import tripous.data.DbConfig;
import tripous.data.DbConnectionInfo;
import tripous.data.DbConnections;
import tripous.data.DbServerType;

import static org.junit.jupiter.api.Assertions.*;

/** Exercises on-disk changes independently of the application's live registry. */
final class StartupConnections {
    //  ● Construction
    /** Prevents instantiation. */
    private StartupConnections() {
    }

    //  ● Fixtures
    /** Describes a local file without opening it. */
    private static DbConnectionInfo connection(String name, String file) {
        var info = new DbConnectionInfo();
        info.setName(name);
        info.setDbServerType(DbServerType.Sqlite);
        info.setConnectionString("Database=" + file);
        return info;
    }
    /** Seeds unrelated registrations before the application reads the file. */
    static void prepare(Path folder) throws IOException {
        var saved = new DbConnections();
        saved.add(connection("Reports", "original.db"));
        saved.add(connection("Removed", "old.db"));
        saved.save(folder.resolve(DbConfig.connectionsFileName()));
    }
    /** Simulates an independent editor while the application awaits the connection dialog. */
    static void edit() throws IOException {
        var saved = new DbConnections();
        saved.add(connection("Reports", "changed.db"));
        saved.add(connection("Added", "extra.db"));
        saved.add(connection(DbConfig.defaultConnectionName().toLowerCase(Locale.ROOT), "other.db"));
        saved.save(SysConfig.appFolderPath().resolve(DbConfig.connectionsFileName()));
    }
    /** Only the selected connection may replace an entry in the latest file. */
    static void verify(Path folder, String database) throws IOException {
        var file = folder.resolve(DbConfig.connectionsFileName());
        var saved = new DbConnections();
        saved.load(file);
        assertEquals(3, saved.list().size());
        assertFalse(saved.contains("Removed"));
        assertEquals("Database=changed.db", saved.get("Reports").connectionString());
        assertEquals("Database=extra.db", saved.get("Added").connectionString());
        assertTrue(saved.get(DbConfig.defaultConnectionName()).connectionString().contains(database));
        checkPermissions(file);
    }
    /** Checks private permissions on platforms that support POSIX file modes. */
    private static void checkPermissions(Path file) throws IOException {
        if (file.getFileSystem().supportedFileAttributeViews().contains("posix")) {
            assertEquals("rw-------", java.nio.file.attribute.PosixFilePermissions.toString(Files.getPosixFilePermissions(file)));
        }
    }
    /** Adds a second registration before restarting a demo and returns the expected file contents. */
    static String addReport(Path folder) throws IOException {
        var file = folder.resolve(DbConfig.connectionsFileName());
        checkPermissions(file);
        var saved = new DbConnections();
        saved.load(file);
        saved.add(connection("Reports", "extra.db"));
        saved.save(file);
        return Files.readString(file);
    }
}
