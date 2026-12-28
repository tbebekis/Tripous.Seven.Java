/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package minierp.lib;

import java.nio.file.Path;
import java.sql.SQLException;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tripous.data.*;

import static org.junit.jupiter.api.Assertions.*;

/** Verifies the two packaged data versions against the actual SQLite schema. */
class SampleDataTest {
    private final DbConnectionInfo info = new DbConnectionInfo();
    private SqlStore store;
    private String userId;

    //  ● Fixture
    /** Installs an isolated database and creates a valid audit user. */
    @BeforeEach
    void prepare(@TempDir Path directory) throws SQLException {
        info.setName("Seed" + UUID.randomUUID().toString().substring(0, 8));
        info.setDbServerType(DbServerType.Sqlite);
        info.setConnectionString("Database=" + directory.resolve("sample.db"));
        SchemaTest.install(info, false);
        store = new SqlStore(info);
        userId = new AppUserAccounts(info).createFirstAdministrator("tester", "First User", UUID.randomUUID() + "Aa1!").id();
    }
    /** Counts rows matching a fixed test query. */
    private int count(String source) throws SQLException {
        return store.integerResult("select count(*) from " + source, -1);
    }

    //  ● Installation
    /** A missing version table must stop installation without recreating the table or writing sample rows. */
    @Test
    void requiresInstalledVersionTable() throws SQLException {
        String table = DbConfig.sysDbIniTableName();
        store.execSql("alter table " + table + " rename to SavedVersionTable");
        assertThrows(SQLException.class, () -> SampleData.load(info, userId));
        assertFalse(store.tableExists(table));
        assertEquals(0, count("Product"));
        assertEquals(0, count("Trade"));
    }
    /** Checks idempotence, seeded identities, preserved numbering and referential integrity. */
    @Test
    void installsOnce() throws SQLException {
        String series = DbConfig.sysNumberSeriesTableName();
        store.execSql("update " + series + " set NextNumber = 1000 where Code = 'Asset'");
        String company = store.stringResult("select Id from Company");
        assertTrue(SampleData.isPending(info));
        assertArrayEquals(new int[]{1, 2}, SampleData.getPendingVersions(info));
        SampleData.load(info, userId);
        SampleData.load(info, userId);
        assertFalse(SampleData.isPending(info));
        assertArrayEquals(new int[0], SampleData.getPendingVersions(info));
        assertEquals(1, count("Company"));
        assertEquals(company, store.stringResult("select Id from Company"));
        assertEquals(1000, store.integerResult("select NextNumber from " + series + " where Code='Asset'", -1));
        assertEquals(8, count("Product"));
        assertEquals(24, count("PriceList"));
        assertEquals(19, count("DocumentType"));
        assertEquals(16, count("StockMovement where SourceModule='SampleData'"));
        assertEquals(16, count("StockBalance"));
        assertEquals(12, count("PersonAddress"));
        assertEquals(2, count("WarehouseLocation"));
        assertEquals(1, count("BillOfMaterial"));
        assertEquals(2, count("ProductImage where ImageBlob is null"));
        assertEquals(0, count("pragma_foreign_key_check"));
        assertEquals(1, count("Trade where Code='DRAFT-SO-SAMPLE-001'"));
    }
    /** Verifies the header, both units and the two levels of tax snapshots. */
    @Test
    void draftTaxes() throws SQLException {
        SampleData.load(info, userId);
        assertEquals(userId, store.stringResult("select CreatedBy from Trade"));
        assertEquals(1, count("""
                Trade T join DocumentType D on D.Id=T.DocumentTypeId
                where D.Code='SAL-ORD' and T.TradeStatusId=1 and T.NetAmount=294
                and T.TaxAmount=65.72 and T.TotalAmount=359.72
                """));
        assertEquals(2, count("TradeLine L join UnitOfMeasure U on U.Id=L.UnitOfMeasureId and U.Name=L.UnitOfMeasureName"));
        assertEquals(1, count("TradeLine where ProductCode='000001' and Quantity=1 and TaxPercent=24 and TaxAmount=60"));
        assertEquals(1, count("TradeLine where ProductCode='000002' and Quantity=2 and TaxPercent=13 and TaxAmount=5.72"));
        assertEquals(2, count("""
                TradeLineTax L join TradeTax T on T.TaxRuleId=L.TaxRuleId and T.TaxAmount=L.TaxAmount
                join TaxRate R on R.Id=T.TaxRateId and R.TaxPercent=T.TaxRatePercent
                where L.TaxRatePercent=T.TaxRatePercent and T.TaxableAmount=L.TaxableAmount
                """));
    }
    /** A failed audit reference must undo the first version and permit a clean retry. */
    @Test
    void rollbackAndRetry() throws SQLException {
        assertThrows(IllegalArgumentException.class, () -> SampleData.load(info, "\u00a0"));
        assertThrows(SQLException.class, () -> SampleData.load(info, UUID.randomUUID().toString()));
        assertArrayEquals(new int[]{1, 2}, SampleData.getPendingVersions(info));
        assertEquals(0, count("Product"));
        assertEquals(0, count("Account"));
        SampleData.load(info, userId);
        assertFalse(SampleData.isPending(info));
    }
    /** Restores the version-one data state and preserves edits when applying version two. */
    @Test
    void resumesWithoutRewritingVersionOne() throws SQLException {
        SampleData.load(info, userId);
        for (String table : new String[]{"TradeLineTax", "TradeTax", "TradeLine", "Trade", "StockBalance",
                "StockMovement", "Asset", "Account"}) {
            store.execSql("delete from " + table);
        }
        store.execSql("update Company set Name='Local company'");
        store.execSql("update " + DbConfig.sysNumberSeriesTableName() + " set NextNumber=1 where Code='Asset'");
        new DbIni(info).writeInteger("MiniErp.SampleData.Version", 1);
        assertArrayEquals(new int[]{2}, SampleData.getPendingVersions(info));
        SampleData.load(info, userId);
        assertEquals("Local company", store.stringResult("select Name from Company"));
        assertEquals(3, store.integerResult("select NextNumber from " + DbConfig.sysNumberSeriesTableName()
                + " where Code='Asset'", -1));
        assertEquals(8, count("Product"));
        assertEquals(16, count("StockMovement"));
        assertEquals(1, count("Trade"));
        assertEquals(0, count("pragma_foreign_key_check"));
        assertFalse(SampleData.isPending(info));
    }
    /** A failure after the first tax snapshot must leave no draft or partially updated seed rows. */
    @Test
    void lateFailureRestoresSeedRows() throws SQLException {
        String company = store.stringResult("select Name from Company");
        String series = DbConfig.sysNumberSeriesTableName();
        int next = store.integerResult("select NextNumber from " + series + " where Code='Asset'", -1);
        store.execSql("""
                create trigger FailTax before insert on TradeTax
                when (select count(*) from TradeTax) = 1
                begin select raise(abort, 'Second tax rejected'); end
                """);
        var failure = assertThrows(SQLException.class, () -> SampleData.load(info, userId));
        assertTrue(failure.getMessage().contains("Second tax rejected"));
        assertEquals(company, store.stringResult("select Name from Company"));
        assertEquals(next, store.integerResult("select NextNumber from " + series + " where Code='Asset'", -1));
        assertEquals(0, count("Trade"));
        assertEquals(0, count("TradeTax"));
        assertEquals(0, count("StockMovement"));
        assertEquals(0, count("Product"));
        assertArrayEquals(new int[]{1, 2}, SampleData.getPendingVersions(info));
    }
}
