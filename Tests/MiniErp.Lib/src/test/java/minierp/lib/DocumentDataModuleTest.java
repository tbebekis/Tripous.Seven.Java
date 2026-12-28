/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package minierp.lib;

import java.sql.SQLException;
import java.time.LocalDate;

import minierp.common.TradeStatus;
import org.junit.jupiter.api.Test;
import tripous.Sys;
import tripous.data.*;

import static org.junit.jupiter.api.Assertions.*;

/** Exercises the shared lifecycle on real trade headers without loading commercial details. */
class DocumentDataModuleTest extends RegistryVersion2Fixture {
    /** Exposes the base posting workflow through a test sales order. */
    private static final class Order extends DocumentDataModule {
        boolean failPosting;
        boolean rejectPosting;
        boolean effectApplied;

        //  ● Document identity
        /** Uses the installed sales order type. */
        @Override
        protected String draftDocumentTypeId() throws SQLException {
            return resolveDocumentTypeId("SAL-ORD");
        }
        /** Uses the trade status column rather than the journal status column. */
        @Override
        protected String statusFieldName() {
            return "TradeStatusId";
        }

        //  ● Posting
        /** Simulates an unmet document prerequisite. */
        @Override
        protected void checkCanPost() {
            if (rejectPosting) {
                throw new IllegalStateException("Missing prerequisite");
            }
        }
        /** Writes an effect in the same transaction and optionally fails after the write. */
        @Override
        protected void onDocumentPosted(SqlTransactionContext transaction, String code, DataRow type) throws SQLException {
            assertEquals("SAL-ORD", type.get("Code"));
            assertEquals(code, lockRow(transaction, "Trade", id()).get("Code"));
            store().execSql(transaction, "update Trade set ExternalRef='posted' where Id=:Id",
                    new SqlParams().add("Id", id()));
            effectApplied = true;
            if (failPosting) {
                throw new IllegalStateException("Posting failed");
            }
        }
    }

    //  ● Fixture
    /** Defines the subset of the trade header used by the base module. */
    @Override
    void registerDescriptors() {
        super.registerDescriptors();
        var def = DataRegistry.addModule("TestOrder", "Test orders", null, "select Id, Code from Trade");
        def.setCodeProvider(SalesOrderDataModule.draftSeriesCode);
        var tbl = def.table();
        tbl.setName("Trade");
        tbl.setKeyField("Id");
        tbl.addId();
        tbl.addString("Code", 40);
        tbl.addString("DocumentTypeId", 40);
        tbl.addInteger("TradeStatusId");
        tbl.addString("PersonId", 40);
        tbl.addString("CurrencyId", 40);
        tbl.addDate("TradeDate");
        tbl.addString("ExternalRef", 96);
        tbl.addDateTime("CreatedAt");
        tbl.addString("CreatedBy", 40);
        tbl.addDateTime("ModifiedAt");
        tbl.addString("ModifiedBy", 40);
    }
    /** Creates an independent session for the same database. */
    private Order order() throws SQLException {
        var order = new Order();
        order.initialize(DataRegistry.modules().get("TestOrder"), context);
        return order;
    }
    /** Inserts a draft using real person, currency and number series references. */
    private Object saveDraft(Order order) throws SQLException {
        order.insert();
        assertEquals(TradeStatus.Draft, order.status());
        assertEquals(SalesOrderDataModule.documentTypeId, order.currentRow().get("DocumentTypeId"));
        assertThrows(IllegalStateException.class, order::post);
        order.currentRow().set("PersonId", store().stringResult("select Id from Person"));
        order.currentRow().set("CurrencyId", store().stringResult("select Id from Currency"));
        order.currentRow().set("TradeDate", LocalDate.now());
        return order.commit(true);
    }
    /** Reads the next final number outside the module transaction. */
    private int nextNumber() throws SQLException {
        return ((Number) store().selectResult("select NextNumber from " + DbConfig.sysNumberSeriesTableName()
                + " where Code='SalesOrder'")).intValue();
    }

    //  ● Posting
    /** Verifies posting guards, rollback of all effects and a successful retry. */
    @Test
    void posting() throws SQLException {
        try (var order = order()) {
            assertEquals(TradeStatus.None, order.status());
            var id = saveDraft(order);
            String draft = (String) order.currentRow().get("Code");
            assertTrue(draft.startsWith("DRAFT-SO-"));
            order.currentRow().set("ExternalRef", "changed");
            assertThrows(IllegalStateException.class, order::post);
            order.cancel();
            order.rejectPosting = true;
            assertEquals("Missing prerequisite", assertThrows(IllegalStateException.class, order::post).getMessage());
            order.rejectPosting = false;
            order.failPosting = true;
            int next = nextNumber();
            assertEquals("Posting failed", assertThrows(IllegalStateException.class, order::post).getMessage());
            assertTrue(order.effectApplied);
            assertEquals(next, nextNumber());
            assertEquals(DataMode.Edit, order.state());
            assertTrue(order.edit(id));
            assertEquals(draft, order.currentRow().get("Code"));
            assertNull(order.currentRow().get("ExternalRef"));
            order.failPosting = false;
            String code = order.post();
            assertTrue(code.startsWith("SO-"));
            assertEquals(next + 1, nextNumber());
            assertEquals(DataMode.None, order.state());
            assertNull(order.currentRow());
            var saved = store().selectResults("select * from Trade where Id=:Id", new SqlParams().add("Id", id));
            assertEquals(code, saved.get("Code"));
            assertEquals("posted", saved.get("ExternalRef"));
            assertTrue(Sys.toBoolean(saved.get("IsLocked")));
            assertNotNull(saved.get("PostingDate"));
            assertEquals(saved.get("PostedAt"), saved.get("ModifiedAt"));
            assertEquals(context.currentUser().id(), saved.get("PostedBy"));
            assertTrue(order.edit(id));
            assertTrue(order.isPosted());
            assertThrows(IllegalStateException.class, order::post);
            assertThrows(IllegalStateException.class, () -> order.delete(id));
            assertThrows(IllegalStateException.class, () -> order.commit(true));
        }
    }
    /** Reading an anonymous module does not grant permission to post. */
    @Test
    void anonymousPosting() throws SQLException {
        try (var order = new Order()) {
            order.initialize(DataRegistry.modules().get("TestOrder"));
            assertTrue(order.edit(store().stringResult("select Id from Trade where Code='DRAFT-SO-SAMPLE-001'")));
            assertEquals("An active user is required to post a document.",
                    assertThrows(IllegalStateException.class, order::post).getMessage());
        }
    }
    /** Rejects an inactive type or series before reserving a final code. */
    @Test
    void inactiveConfiguration() throws SQLException {
        try (var order = order()) {
            saveDraft(order);
            int next = nextNumber();
            store().execSql("update DocumentType set IsActive=0 where Code='SAL-ORD'");
            assertEquals("The document type is unavailable.",
                    assertThrows(IllegalStateException.class, order::post).getMessage());
            store().execSql("update DocumentType set IsActive=1 where Code='SAL-ORD'");
            store().execSql("update " + DbConfig.sysNumberSeriesTableName() + " set IsActive=0 where Code='SalesOrder'");
            assertThrows(IllegalStateException.class, order::post);
            assertFalse(order.effectApplied);
            assertEquals(next, nextNumber());
        }
    }
    /** Checks posting after an update without reloading the saved draft. */
    @Test
    void postWithoutReselect() throws SQLException {
        try (var order = order()) {
            saveDraft(order);
            order.currentRow().set("ExternalRef", "updated");
            order.commit(false);
            assertTrue(order.post().startsWith("SO-"));
        }
    }
    /** Detects edits made by another session before both saving and posting. */
    @Test
    void concurrentEdit() throws SQLException {
        try (var first = order(); var second = order()) {
            var id = saveDraft(first);
            assertTrue(second.edit(id));
            first.currentRow().set("ExternalRef", "first");
            first.commit(true);
            assertThrows(IllegalStateException.class, second::post);
            second.currentRow().set("ExternalRef", "second");
            assertThrows(IllegalStateException.class, () -> second.commit(true));
            second.cancel();
            assertTrue(second.edit(id));
            assertEquals("first", second.currentRow().get("ExternalRef"));
            second.delete(id);
            assertFalse(first.edit(id));
        }
    }
    /** Rejects a locked or cancelled draft even when the status column still says Draft. */
    @Test
    void lockedDraft() throws SQLException {
        try (var order = order()) {
            var id = saveDraft(order);
            var params = new SqlParams().add("Id", id);
            for (String flag : new String[]{"IsLocked", "IsCancelled"}) {
                store().execSql("update Trade set " + flag + "=1 where Id=:Id", params);
                assertThrows(IllegalStateException.class, order::post);
                assertEquals("The document is no longer an unlocked draft.",
                        assertThrows(IllegalStateException.class, () -> order.commit(true)).getMessage());
                order.cancel();
                assertEquals("The document is no longer an unlocked draft.",
                        assertThrows(IllegalStateException.class, () -> order.delete(id)).getMessage());
                store().execSql("update Trade set " + flag + "=0 where Id=:Id", params);
                assertTrue(order.edit(id));
            }
        }
    }
    /** Allows inspection of terminal states and isolates documents of another type. */
    @Test
    void documentTypeAndStatus() throws SQLException {
        try (var order = order()) {
            var id = saveDraft(order);
            var params = new SqlParams().add("Id", id);
            order.currentRow().set("TradeStatusId", TradeStatus.Posted.value());
            assertThrows(IllegalStateException.class, () -> order.commit(true));
            order.cancel();
            for (var status : new TradeStatus[]{TradeStatus.Completed, TradeStatus.Cancelled}) {
                store().execSql("update Trade set TradeStatusId=:Status where Id=:Id",
                        new SqlParams().add("Status", status.value()).add("Id", id));
                assertTrue(order.edit(id));
                assertEquals(status, order.status());
                assertThrows(IllegalStateException.class, () -> order.delete(id));
                assertThrows(IllegalStateException.class, () -> order.commit(true));
                order.cancel();
            }
            store().execSql("update Trade set TradeStatusId=1, DocumentTypeId=(select Id from DocumentType where Code='SAL-INV') where Id=:Id", params);
            assertFalse(order.edit(id));
            assertThrows(IllegalStateException.class, () -> order.delete(id));
        }
    }
}
