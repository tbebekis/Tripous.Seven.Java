/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.tests;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.io.TempDir;
import tripous.Json;
import tripous.PropertyChangedArgs;
import tripous.SysConfig;
import tripous.data.Db;
import tripous.data.DbConfig;
import tripous.data.DbConnectionInfo;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.*;

/** Exercises shared data files in isolated application folders. */
class DbFilesTest {
    private final String settings = Json.serialize(Db.settings());
    private final String settingsFile = Db.dbGlobalSettingsFileName();
    private final String connectionsFile = DbConfig.connectionsFileName();
    private final List<DbConnectionInfo> registrations = new ArrayList<>(Db.connections().list());

    //  ● Test isolation
    /** Restores the original shared settings and registered objects. */
    @AfterEach
    void restore() {
        SysConfig.setAppFolderPath(null);
        Db.setDbGlobalSettingsFileName(settingsFile);
        DbConfig.setConnectionsFileName(connectionsFile);
        Json.populateObject(Db.settings(), settings);
        Db.connections().list().clear();
        Db.connections().list().addAll(registrations);
    }

    //  ● Application files
    /** Missing files leave both objects untouched and the first save creates the folder. */
    @Test
    void usesDefaultNamesAndKeepsLiveObjects(@TempDir Path temp) throws IOException {
        Path folder = temp.resolve("Δοκιμή");
        SysConfig.setAppFolderPath(folder);
        var shared = Db.settings();
        var list = Db.connections().list();
        list.clear();
        var info = new DbConnectionInfo();
        info.setName("Main");
        info.setConnectionString("Database='[Data]/δοκιμή;a.db'");
        Db.connections().add(info);
        shared.setDefaultRowLimit(120);
        Db.settings().load();
        Db.connections().load();
        assertSame(info, Db.getConnectionInfo("main"));
        assertEquals(120, shared.defaultRowLimit());
        assertFalse(Files.exists(folder));
        Db.settings().save();
        Db.connections().save();
        assertTrue(Files.isRegularFile(folder.resolve("DbGlobalSettings.json")));
        assertTrue(Files.isRegularFile(folder.resolve("DbConnections.json")));
        list.clear();
        shared.setDefaultRowLimit(80);
        var events = new ArrayList<String>();
        Consumer<PropertyChangedArgs> listener = args -> events.add(args.propertyName());
        shared.addPropertyChangedListener(listener);
        try {
            Db.settings().load();
            Db.connections().load();
            assertSame(shared, Db.settings());
            assertEquals(120, shared.defaultRowLimit());
            assertEquals(List.of("defaultRowLimit"), events);
            assertSame(list, Db.connections().list());
            assertEquals(info.connectionString(), Db.getConnectionInfo("main").connectionString());
        } finally {
            shared.removePropertyChangedListener(listener);
        }
    }
    /** Each operation resolves the current file names and validates incoming content. */
    @Test
    void honorsCustomFileNamesAndRejectsBadFiles(@TempDir Path temp) throws IOException {
        SysConfig.setAppFolderPath(temp);
        Db.setDbGlobalSettingsFileName("config/data.json");
        DbConfig.setConnectionsFileName("config/sources.json");
        Db.settings().save();
        Db.connections().save();
        Path data = temp.resolve("config/data.json");
        Path sources = temp.resolve("config/sources.json");
        assertTrue(Files.isRegularFile(data));
        assertTrue(Files.isRegularFile(sources));
        Files.writeString(data, "{\"DefaultRowLimit\":222}");
        Files.writeString(sources, "{\"List\":[{\"Name\":\"Main\"}]}");
        Db.settings().load();
        Db.connections().load();
        assertEquals(222, Db.settings().defaultRowLimit());
        var main = Db.getConnectionInfo("Main");
        Files.writeString(data, "{\"DefaultRowLimit\":333,\"DefaultCommandTimeoutSeconds\":\"oops\"}");
        Files.writeString(sources, "{\"List\":[{\"Name\":\"Main\"},{\"Name\":\"MAIN\"}]}");
        assertThrows(RuntimeException.class, () -> Db.settings().load());
        assertThrows(IllegalStateException.class, () -> Db.connections().load());
        assertEquals(222, Db.settings().defaultRowLimit());
        assertSame(main, Db.getConnectionInfo("Main"));
    }
    /** Explicit paths bypass the application folder for both reading and writing. */
    @Test
    void savesAndRestoresAllSettings(@TempDir Path temp) throws IOException {
        SysConfig.setAppFolderPath(temp.resolve("unused"));
        var shared = Db.settings();
        shared.setDefaultRowLimit(220);
        shared.setDefaultCommandTimeoutSeconds(48);
        shared.setLocatorMinimumSearchTextLength(5);
        shared.setLocatorMaximumDropDownRows(110);
        shared.setIdFieldsVisible(true);
        shared.setLogSqlStatements(true);
        Path file = temp.resolve("custom.json");
        shared.save(file);
        Json.populateObject(shared, "{}");
        shared.load(file);
        assertEquals(220, shared.defaultRowLimit());
        assertEquals(48, new DbConnectionInfo().commandTimeoutSeconds());
        assertEquals(5, shared.locatorMinimumSearchTextLength());
        assertEquals(110, shared.locatorMaximumDropDownRows());
        assertTrue(shared.idFieldsVisible());
        assertTrue(shared.logSqlStatements());
        assertFalse(Files.exists(SysConfig.appFolderPath()));
    }
}
