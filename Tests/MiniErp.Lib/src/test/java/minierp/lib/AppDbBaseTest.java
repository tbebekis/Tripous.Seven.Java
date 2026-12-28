/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package minierp.lib;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.sql.SQLException;
import java.util.UUID;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tripous.data.*;
import tripous.samples.FirstAccountCreator;

import static org.junit.jupiter.api.Assertions.*;

/** Exercises both setup paths against a fresh Mini ERP database. */
class AppDbBaseTest {
    private final String previous = DbConfig.defaultConnectionName();
    private final DbConnectionInfo info = new DbConnectionInfo();
    private final String password = UUID.randomUUID() + "Aa1!";
    private SqlStore store;

    /** Supplies a host with optional sample records. */
    private static class Host extends AppDbBase {
        /** Chooses whether the first account also installs the demonstration records. */
        Host(boolean samples) {
            super(samples);
        }
    }

    //  ● Fixture
    /** Makes each database the default only for the lifetime of the test. */
    @BeforeEach
    void prepare(@TempDir Path directory) {
        info.setName("ERP" + UUID.randomUUID().toString().substring(0, 8));
        info.setDbServerType(DbServerType.Sqlite);
        info.setConnectionString("Database=" + directory.resolve("first.db"));
        DbConfig.setDefaultConnectionName(info.name());
        store = new SqlStore(info);
    }
    /** Releases all database registrations made during startup. */
    @AfterEach
    void release() {
        DbConfig.setDefaultConnectionName(previous);
        Db.connections().remove(info.name());
        DbSchemas.remove(info.name());
        Schemas.list().removeIf(schema -> info.name().equals(schema.connectionName()));
    }
    /** Rejects the second tax summary after both sample versions have written rows. */
    private void rejectDraft() throws SQLException {
        store.execSql("""
                create trigger FailTax before insert on TradeTax
                when (select count(*) from TradeTax) = 1
                begin select raise(abort, 'Second tax rejected'); end
                """);
    }
    /** Checks durable state outside the failed transaction. */
    private void assertEmpty() throws SQLException {
        for (String table : new String[]{DbConfig.sysAppUserTableName(), "Product", "StockMovement", "Trade", "TradeTax"}) {
            assertEquals(0, store.integerResult("select count(*) from " + table, -1), table);
        }
        assertArrayEquals(new int[]{1, 2}, SampleData.getPendingVersions(info));
    }
    /** Verifies the draft audit identity, version marker and administrator after a retry. */
    private void assertInstalled(Host host) throws SQLException {
        var user = host.getAccounts().authenticate("owner", password);
        assertNotNull(user);
        assertEquals(user.id(), store.stringResult("select CreatedBy from Trade"));
        assertEquals(1, store.integerResult("select count(*) from Trade", -1));
        assertEquals(2, store.integerResult("select count(*) from TradeTax", -1));
        assertFalse(SampleData.isPending(info));
        assertNull(host.createFirstAccount("again", "Another user", password));
    }

    //  ● Setup
    /** Saves the selected connection and waits for the first administrator before loading samples. */
    @Test
    void interactive(@TempDir Path directory) throws Exception {
        var file = directory.resolve("settings/connections.json");
        var host = new Host(true);
        host.initializeConnection(null, file, false);
        assertNull(host.getReadyConnection());
        assertNull(host.createFirstAccount("owner", "Owner", password));
        assertThrows(IllegalArgumentException.class, () -> host.createDatabase(null, null));
        host.createDatabase(DbServerType.Sqlite, info.connectionString(), 39);
        assertSame(host.getConfiguredConnection(), host.getReadyConnection());
        assertEquals(39, AppDbBase.loadSavedConnection(file, null, null).commandTimeoutSeconds());
        if (Files.getFileStore(file).supportsFileAttributeView("posix")) {
            assertEquals(PosixFilePermissions.fromString("rw-------"), Files.getPosixFilePermissions(file));
        }
        assertEmpty();
        rejectDraft();
        var error = assertThrows(SQLException.class, () -> host.createFirstAccount("owner", "Owner", password));
        assertTrue(error.getMessage().contains("Second tax rejected"));
        assertEmpty();
        store.execSql("drop trigger FailTax");
        assertNotNull(host.createFirstAccount("owner", "Owner", password));
        assertInstalled(host);
        assertArrayEquals(new String[]{"en-US", "el-GR"}, AppDbBase.loadLoginCultures());
    }
    /** Uses the same account entry point as the configuration bootstrap before publication. */
    @Test
    void unattended() throws Exception {
        SchemaTest.install(info, false);
        rejectDraft();
        var host = new Host(true) {
            /** Supplies configured credentials before the service is published. */
            @Override
            protected void onPrepared(FirstAccountCreator createAccount) throws SQLException {
                assertNull(getReadyConnection());
                assertNull(getAccounts());
                createAccount.create("owner", "Owner", password);
            }
        };
        var error = assertThrows(SQLException.class, () -> host.initializeConnection(info));
        assertTrue(error.getMessage().contains("Second tax rejected"));
        assertNull(host.getReadyConnection());
        assertNull(host.getAccounts());
        assertNull(Db.connections().find(info.name()));
        assertEmpty();
        store.execSql("drop trigger FailTax");
        host.initializeConnection(info);
        assertInstalled(host);
    }
    /** Leaves an existing installation untouched even when a later host requests samples. */
    @Test
    void noSamples() throws Exception {
        var host = new Host(false);
        host.initializeConnection(info, null, true);
        assertSame(info, host.getConfiguredConnection());
        assertNull(host.getReadyConnection());
        host.createDatabase(null, null);
        assertNotNull(host.createFirstAccount("owner", "Owner", password));
        assertTrue(host.getAccounts().hasUsers());
        var reopened = new Host(true) {
            /** A configured account must never replace an existing administrator. */
            @Override
            protected void onPrepared(FirstAccountCreator createAccount) throws SQLException {
                createAccount.create("again", "Another user", password);
            }
        };
        reopened.initializeConnection(info);
        assertNotNull(reopened.getAccounts().authenticate("owner", password));
        assertNull(reopened.createFirstAccount("again", "Another user", password));
        assertTrue(SampleData.isPending(info));
        assertEquals(0, store.integerResult("select count(*) from Product", -1));
    }
    /** Both overloads leave commit and rollback to the caller, including repeated loads. */
    @Test
    void callerTransaction() throws Exception {
        var host = new Host(false);
        host.initializeConnection(info);
        try (var transaction = store.beginTransactionContext()) {
            var user = host.getAccounts().createFirstAdministrator(transaction, "owner", "Owner", password);
            SampleData.load(info, transaction, user.id());
            SampleData.load(info, transaction, user.id());
            assertEquals(2, DbIni.forExistingTable(store).readInteger(transaction, "MiniErp.SampleData.Version", -1));
            assertEquals(1, store.integerResult(transaction, "select count(*) from Trade", -1));
            transaction.rollback();
        }
        assertEmpty();
    }
}
