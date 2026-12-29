/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package minierp.lib;

import java.sql.SQLException;
import java.util.List;

import minierp.common.TradeType;
import org.junit.jupiter.api.Test;
import tripous.Sys;
import tripous.TypeStore;
import tripous.data.*;

import static org.junit.jupiter.api.Assertions.*;

/** Exercises document type configuration and the live module lookup. */
class RegistryDocumentTypeTest extends RegistryVersion2Fixture {
    /** Represents two registered document names sharing a single implementation. */
    public static final class TestDocument extends DocumentDataModule {
        //  ● Construction
        /** Creates a test document for type discovery. */
        public TestDocument() {
        }

        //  ● Document identity
        /** Returns the installed order type. */
        @Override
        protected String draftDocumentTypeId() throws SQLException {
            return resolveDocumentTypeId("SAL-ORD");
        }
        /** Returns the trade lifecycle column. */
        @Override
        protected String statusFieldName() {
            return "TradeStatusId";
        }
    }

    //  ● Lookup
    /** Includes document descendants in name order and reflects changes without recreating the source. */
    @Test
    void moduleNames() throws SQLException {
        var source = DataRegistry.lookups().get("ModuleName").create();
        assertInstanceOf(DocumentModuleLookupSource.class, source);
        assertNull(source.findItem("Asset"));
        assertNull(source.findItem("Account"));
        int initial = source.getList().size();
        TypeStore.register(TestDocument.class);
        var second = DataRegistry.addModule("ZTest", null, TestDocument.class.getName());
        assertEquals("ZTest", source.findItem("ZTest").displayText());
        DataRegistry.addModule("aTest", null, TestDocument.class.getName());
        DataRegistry.addModule("UnknownTest", null, "missing.DocumentClass");
        var items = source.getList();
        assertEquals(initial + 2, items.size());
        var names = items.stream().map(LookupItem::displayText).toList();
        assertEquals(names.stream().sorted(String.CASE_INSENSITIVE_ORDER).toList(), names);
        assertEquals(names, items.stream().map(LookupItem::value).toList());
        assertTrue(names.contains("aTest"));
        assertFalse(names.contains("UnknownTest"));
        DataRegistry.modules().remove(second);
        assertNull(source.findItem("ZTest"));
    }

    //  ● Document types
    /** Checks the list, joined series filter and lookup bindings against the installed types. */
    @Test
    void list() throws SQLException {
        var def = DataRegistry.modules().get("DocumentType");
        def.checkDescriptor();
        var tbl = def.table();
        assertEquals(List.of("Posting", "Cancellation", "Output", "Appearance", "Notes"), tbl.fieldGroups());
        assertEquals("ModuleName", tbl.getField("ModuleName").lookupSource());
        assertEquals("DocumentType", tbl.getField("CancellationTargetId").lookupSource());
        assertEquals(DbConfig.sysNumberSeriesTableName(), tbl.getField("NumberSeriesId").lookupSource());
        try (var module = def.create(context)) {
            var select = def.selectList().getFirst();
            assertEquals(19, module.listSelect(select));
            assertEquals(26, select.columnTypes().size());
            for (var field : select.columnTypes().keySet()) {
                assertNotNull(module.listTable().findColumn(field), field);
            }
            var filters = module.getListFilterDefinitions(select);
            assertEquals(22, filters.size());
            var selected = new SqlFilterDefs();
            selected.add(filters.get("NumberSeries__Code").setValue("SalesOrder"));
            assertEquals(1, module.listSelect(select, selected));
            var row = module.listTable().rows().getFirst();
            assertEquals("SAL-ORD", row.get("Code"));
            assertEquals("Sales", row.get("TradeType"));
            assertEquals("SalesOrder", row.get("ModuleName"));
        }
    }
    /** Persists posting and cancellation settings for a new type. */
    @Test
    void configuration() throws SQLException {
        TypeStore.register(TestDocument.class);
        DataRegistry.addModule("TestOrder", null, TestDocument.class.getName());
        var source = DataRegistry.lookups().get("ModuleName").create();
        try (var module = DataRegistry.modules().get("DocumentType").create(context)) {
            module.insert();
            var row = module.currentRow();
            assertTrue(Sys.toBoolean(row.get("IsActive")));
            assertFalse(Sys.toBoolean(row.get("IsSystem")));
            assertEquals(0, row.get("StockDirection"));
            row.set("Code", "TEST-CANCEL");
            row.set("Name", "Test cancellation");
            row.set("TradeTypeId", TradeType.Sales.value());
            row.set("NumberSeriesId", store().stringResult("select NumberSeriesId from DocumentType where Code='SAL-ORD'"));
            row.set("ModuleName", source.findItem("TestOrder").value());
            row.set("IsCancellation", 1);
            row.set("CancellationTargetId", SalesOrderDataModule.documentTypeId);
            row.set("AffectsStock", 1);
            row.set("StockDirection", -1);
            row.set("PrintTemplate", "TestTemplate");
            var id = module.commit(true);
            assertTrue(module.edit(id));
            var saved = module.currentRow();
            assertEquals("TestOrder", saved.get("ModuleName"));
            assertTrue(Sys.toBoolean(saved.get("IsCancellation")));
            assertEquals(SalesOrderDataModule.documentTypeId, saved.get("CancellationTargetId"));
            assertTrue(Sys.toBoolean(saved.get("AffectsStock")));
            assertEquals(-1, saved.get("StockDirection"));
            assertEquals("TestTemplate", saved.get("PrintTemplate"));
        }
    }
}
