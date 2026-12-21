/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.data;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tripous.TripousRuntimeException;

import java.nio.file.Path;
import java.sql.SQLException;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/** Exercises schema upgrades and recovery against disposable databases. */
class SchemaExecutorTest {
    private final DbConnectionInfo info = new DbConnectionInfo();
    private final Schema schema = new Schema();
    private SqlStore store;
    private String entry;

    //  ● Private methods
    /** Describes a table or view using application-authored neutral SQL. */
    private static SchemaItem item(String name, String sql) {
        var item = new SchemaItem();
        item.setName(name);
        item.setSqlText(sql);
        return item;
    }

    //  ● Disposable server databases
    /** Isolates schema registrations and settings from any other objects in the test database. */
    static void verifyServer(DbConnectionInfo source, SqlStore store) throws SQLException {
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        String table = "tp_items_" + suffix;
        String view = "tp_view_" + suffix;
        String settings = "tp_ini_" + suffix;
        String previous = DbConfig.sysDbIniTableName();
        var connection = new DbConnectionInfo();
        connection.setName("Upgrade-" + suffix);
        connection.setDbServerType(source.dbServerType());
        connection.setConnectionString(source.connectionString());
        Db.connections().add(connection);
        try {
            DbConfig.setSysDbIniTableName(settings);
            verifyUpgrade(connection, store, table, view);
        } finally {
            DbConfig.setSysDbIniTableName(previous);
            Db.connections().remove(connection.name());
            try (var context = store.beginTransactionContext()) {
                if (store.viewExists(context, view)) {
                    store.execSql(context, "DROP VIEW " + view);
                }
                context.commit();
            }
            String purge = source.dbServerType() == DbServerType.Oracle ? " PURGE" : "";
            for (String name : List.of(table, settings)) {
                if (store.tableExists(name)) {
                    store.execSql("DROP TABLE " + name + purge);
                }
            }
        }
    }
    /** Upgrades populated data, fails after a committed view and retries the pending version only. */
    private static void verifyUpgrade(DbConnectionInfo connection, SqlStore store, String table, String view)
            throws SQLException {
        var upgrade = new Schema();
        upgrade.setConnectionName(connection.name());
        upgrade.setDomain("Application");
        String key = "Database.Version." + connection.name() + ".Application";
        var first = upgrade.findOrAdd(1);
        var definition = new DataTableDef();
        definition.setName(table);
        definition.addInt64("id").setIsPrimaryKey(true);
        first.tables().add(item(table, definition.getDefText()));
        first.statementsAfter().add("INSERT INTO " + table + " (id) VALUES (1)");
        upgrade.execute();
        var settings = new DbIni(connection);
        assertEquals(1, settings.readInteger(key, -1));

        var third = upgrade.findOrAdd(3);
        var second = upgrade.findOrAdd(2);
        var label = new DataTableDef().addString("label_text", 32);
        second.statements().add(connection.getSqlProvider().addColumnSql(table, label));
        second.statementsAfter().add("UPDATE " + table + " SET label_text = 'original' WHERE id = 1");
        third.views().add(item(view, "CREATE VIEW " + view + " AS SELECT id, label_text FROM " + table));
        third.statementsAfter().add("INSERT INTO " + table + " (id, label_text) VALUES (2, '@INT64')");
        third.statementsAfter().add("INSERT INTO " + table + " (id) VALUES (1)");
        var failure = assertThrows(TripousSqlException.class, upgrade::execute);
        assertEquals(3, failure.data().get("Schema.Version"));
        assertEquals("Statement after", failure.data().get("Schema.Operation"));
        assertEquals(third.statementsAfter().getLast(), failure.data().get("Schema.SqlText"));
        assertEquals(2, settings.readInteger(key, -1));
        assertEquals(1, store.integerResult("SELECT COUNT(*) FROM " + view, -1));
        assertEquals("original", store.selectResult("SELECT label_text FROM " + view + " WHERE id = 1"));

        third.statementsAfter().removeLast();
        upgrade.execute();
        assertEquals(3, settings.readInteger(key, -1));
        upgrade.execute();
        assertEquals(2, store.integerResult("SELECT COUNT(*) FROM " + view, -1));
        assertEquals("@INT64", store.selectResult("SELECT label_text FROM " + view + " WHERE id = 2"));
    }

    //  ● Test database
    /** Uses a differently cased lookup name to verify the stored key uses the registered name. */
    @BeforeEach
    void registerConnection(@TempDir Path folder) {
        info.setName("Schema-" + UUID.randomUUID());
        info.setConnectionString("Database=" + folder.resolve("upgrade.db"));
        Db.connections().add(info);
        schema.setDomain("Application");
        schema.setConnectionName(info.name().toUpperCase(Locale.ROOT));
        entry = "Database.Version." + info.name() + ".Application";
        store = new SqlStore(info);
    }
    /** Removes only this test's connection. */
    @AfterEach
    void removeConnection() {
        Db.connections().remove(info.name());
    }

    //  ● Execution
    /** Validation covers all versions before even the settings table is created. */
    @Test
    void validatesBeforeDatabaseAccess() throws SQLException {
        schema.findOrAdd(1).addLookup("City");
        schema.findOrAdd(2).views().add(new SchemaItem());
        assertThrows(IllegalArgumentException.class, schema::execute);
        assertFalse(store.tableExists("SYS_INI"));
        assertFalse(store.tableExists("City"));
    }
    /** Versions run in numerical order once per domain without reordering the declarations. */
    @Test
    void runsPendingVersionsOnly() throws SQLException {
        var later = schema.findOrAdd(5);
        later.statements().add("INSERT INTO City (Id, Name) VALUES (1, 'Athens')");
        var earlier = schema.findOrAdd(2);
        earlier.addLookup("City", DataFieldType.Integer);
        schema.execute();
        schema.execute();
        assertEquals(List.of(later, earlier), schema.versions());
        var ini = new DbIni(info);
        assertEquals(5, ini.readInteger(entry, -1));
        assertEquals(1, store.integerResult("SELECT COUNT(*) FROM City", -1));
        schema.findOrAdd(6).statementsAfter().add("INSERT INTO City (Id, Name) VALUES (2, 'Patras')");
        schema.execute();
        assertEquals(6, ini.readInteger(entry, -1));
        var system = new Schema();
        system.setDomain("System");
        system.setConnectionName(info.name());
        system.findOrAdd(1).statements().add("INSERT INTO City (Id, Name) VALUES (3, 'Drama')");
        system.execute();
        assertEquals(3, store.integerResult("SELECT COUNT(*) FROM City", -1));
        assertEquals(1, ini.readInteger("Database.Version." + info.name() + ".System", -1));
        assertEquals(6, ini.readInteger(entry, -1));
    }
    /** All statement groups and views expand tokens while quoted text remains unchanged. */
    @Test
    void expandsTokensInExecutionOrder() throws SQLException {
        var version = schema.findOrAdd(1);
        version.statementsBefore().add(null);
        version.statementsBefore().add("CREATE TABLE Seed (Id @INT64 @NOT_NULL PRIMARY KEY)");
        version.tables().add(item("Customer", "CREATE TABLE Customer (Id @INT64 @NOT_NULL PRIMARY KEY)"));
        version.views().add(item("CustomerView",
                "CREATE VIEW CustomerView AS SELECT CAST(Id AS @INT64) AS Id FROM Customer"));
        version.statements().add(" ");
        version.statements().add("ALTER TABLE Customer ADD Remarks @NVARCHAR(200) @NULL");
        version.statements().add("INSERT INTO Customer (Id) VALUES (1)");
        version.statements().add("INSERT INTO Seed SELECT Id FROM CustomerView");
        version.statementsAfter().add("");
        version.statementsAfter().add("INSERT INTO Customer VALUES (CAST('42' AS @INT64), '@NVARCHAR(200) @NULL')");
        schema.execute();
        assertEquals(1, store.integerResult("SELECT Id FROM Seed", -1));
        assertEquals("@NVARCHAR(200) @NULL", store.selectResult("SELECT Remarks FROM Customer WHERE Id = 42"));
        assertEquals(2, store.integerResult("SELECT COUNT(*) FROM CustomerView", -1));
        assertTrue(version.views().getFirst().sqlText().contains("@INT64"));
    }

    //  ● Recovery
    /** SQLite rolls back the first phase without undoing an earlier completed version. */
    @Test
    void rollsBackFailedFirstPhase() throws SQLException {
        schema.findOrAdd(1).addLookup("City");
        var version = schema.findOrAdd(2);
        version.addLookup("Country");
        version.statements().add("INVALID SQL @INT64");
        var error = assertThrows(TripousSqlException.class, schema::execute);
        assertEquals("Create objects", error.data().get("Schema.Phase"));
        assertEquals("Statement before first commit", error.data().get("Schema.Operation"));
        assertEquals("INVALID SQL @INT64", error.data().get("Schema.SqlText"));
        assertTrue(store.tableExists("City"));
        assertFalse(store.tableExists("Country"));
        assertEquals(1, new DbIni(info).readInteger(entry, -1));
        version.statements().clear();
        schema.execute();
        assertTrue(store.tableExists("Country"));
        assertEquals(2, new DbIni(info).readInteger(entry, -1));
    }
    /** A retry skips committed objects by name but repeats statements of the incomplete version. */
    @Test
    void retriesAfterSecondPhaseFailure() throws SQLException {
        var version = schema.findOrAdd(1);
        version.tables().add(item("Customer", "CREATE TABLE Customer (Id integer PRIMARY KEY)"));
        version.views().add(item("CustomerView", "CREATE VIEW CustomerView AS SELECT Id FROM Customer"));
        version.statements().add("INSERT INTO Customer DEFAULT VALUES");
        version.statementsAfter().add("INSERT INTO Customer VALUES (100)");
        version.statementsAfter().add("INVALID SQL");
        var error = assertThrows(TripousSqlException.class, schema::execute);
        var cause = assertInstanceOf(SQLException.class, error.getCause());
        assertEquals(cause.getErrorCode(), error.getErrorCode());
        assertEquals("Application", error.data().get("Schema.Domain"));
        assertEquals(info.name(), error.data().get("Schema.Connection"));
        assertEquals(1, error.data().get("Schema.Version"));
        assertEquals("Subsequent structural statements", error.data().get("Schema.Phase"));
        assertEquals("Statement after", error.data().get("Schema.Operation"));
        assertEquals("INVALID SQL", error.data().get("Schema.SqlText"));
        assertEquals("INVALID SQL", error.data().get("SQL Statement"));
        assertFalse(cause instanceof TripousSqlException);
        assertNotNull(error.data().get("Schema.Recovery"));
        var ini = new DbIni(info);
        assertEquals(-1, ini.readInteger(entry, -1));
        assertEquals(1, store.integerResult("SELECT COUNT(*) FROM CustomerView", -1));
        version.statementsAfter().removeLast();
        schema.execute();
        schema.execute();
        assertEquals(1, ini.readInteger(entry, -1));
        assertEquals(3, store.integerResult("SELECT COUNT(*) FROM CustomerView", -1));
    }
    /** Failure while recording the version rolls back both the marker and the last statements. */
    @Test
    void recordsVersionInSecondTransaction() throws SQLException {
        var ini = new DbIni(info);
        var version = schema.findOrAdd(1);
        version.statementsBefore().add("CREATE TABLE Items (Id integer)");
        version.statementsAfter().add("INSERT INTO Items VALUES (1)");
        var failure = new TripousRuntimeException("Failed after writing version");
        failure.data().put("Detail", "retained");
        var error = assertThrows(TripousRuntimeException.class, () ->
                SchemaExecutor.execute(version, info, schema.domain(), context -> {
                    ini.writeInteger(context, entry, 1);
                    throw failure;
                }));
        assertSame(failure, error);
        assertEquals("retained", error.data().get("Detail"));
        assertEquals("Record schema version", error.data().get("Schema.Operation"));
        assertFalse(error.data().containsKey("Schema.SqlText"));
        assertEquals(-1, ini.readInteger(entry, -1));
        assertEquals(0, store.integerResult("SELECT COUNT(*) FROM Items", -1));
    }
}
