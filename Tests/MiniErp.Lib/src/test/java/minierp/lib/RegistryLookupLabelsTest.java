/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package minierp.lib;

import java.sql.SQLException;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import tripous.data.*;

import static org.junit.jupiter.api.Assertions.*;

/** Exercises lookup labels through the same list queries and filters used by DataForm. */
class RegistryLookupLabelsTest extends RegistryVersion2Fixture {
    //  ● List filters
    /** Verifies that a typed label can select a linked row and reject unrelated rows. */
    private void checkFilter(DataModule module, String column, Object value, Object id) throws SQLException {
        var select = module.moduleDef().selectList().getFirst();
        assertEquals(EnumSet.of(DataColumnType.Text), select.columnTypes().get(column), column);
        var filter = module.getListFilterDefinitions(select).get(column);
        assertEquals(DataFieldType.String, filter.filterDataType(), column);
        var filters = new SqlFilterDefs();
        filters.add(filter.setConditionOp(ConditionOp.Equal).setValue(value));
        assertTrue(module.listSelect(select, filters) > 0, column);
        assertTrue(module.listTable().rows().stream().anyMatch(row -> id.equals(row.get("Id"))), column);
        for (var row : module.listTable().rows()) {
            assertEquals(value, row.get(column), column);
        }
        filter.setValue("No matching label in this fixture");
        assertEquals(0, module.listSelect(select, filters), column);
    }
    /** Links two sample rows and leaves the referenced row without a parent. */
    private void checkReference(String table, String key, String alias) throws SQLException {
        var store = store();
        var rows = store.select("select Id, Code, Name from " + table + " order by Code").rows();
        var parent = rows.getFirst();
        var parentId = parent.get("Id");
        var childId = rows.get(1).get("Id");
        assertEquals(1, store.execSql("update " + table + " set " + key + "=null where Id=:Id", Map.of("Id", parentId)));
        assertEquals(1, store.execSql("update " + table + " set " + key + "=:Ref where Id=:Id",
                Map.of("Ref", parentId, "Id", childId)));
        var def = DataRegistry.modules().get(table);
        try (var module = def.create(context)) {
            assertEquals(rows.size(), module.listSelect(def.selectList().getFirst()), table);
            var list = module.listTable().rows();
            var root = list.stream().filter(row -> parentId.equals(row.get("Id"))).findFirst().orElseThrow();
            var child = list.stream().filter(row -> childId.equals(row.get("Id"))).findFirst().orElseThrow();
            assertNull(root.get(key));
            assertEquals(parentId, child.get(key));
            for (String field : List.of("Code", "Name")) {
                String column = alias + "__" + field;
                assertEquals("", root.get(column), column);
                assertEquals(parent.get(field), child.get(column), column);
                checkFilter(module, column, parent.get(field), childId);
            }
        }
    }

    //  ● Projections
    /** Covers the four hierarchies and the cancellation target. */
    @Test
    void selfReferences() throws SQLException {
        checkReference("Category", "ParentId", "Parent");
        checkReference("CostCenter", "ParentCostCenterId", "ParentCostCenter");
        checkReference("TaxJurisdiction", "ParentId", "Parent");
        checkReference("Account", "ParentAccountId", "ParentAccount");
        checkReference("DocumentType", "CancellationTargetId", "CancellationTarget");
    }
    /** Keeps unassigned assets and follows the supplier lookup when the code is null. */
    @Test
    void supplierDisplayName() throws SQLException {
        var store = store();
        var source = store.select("""
                select S.Id, S.SupplierCode, P.Name from ProductSupplier S
                join Product P on P.Id = S.ProductId where S.SupplierCode = 'LAP-14'
                """).rows().getFirst();
        var supplier = source.get("Id");
        var id = store.stringResult("select Id from Asset where SerialNumber='QA-LAPTOP-001'");
        assertEquals(1, store.execSql("update Asset set SupplierId=null where Id<>:Id", Map.of("Id", id)));
        var def = DataRegistry.modules().get("Asset");
        try (var module = def.create(context)) {
            var select = def.selectList().getFirst();
            String column = "Supplier__DisplayName";
            for (String field : List.of("SupplierCode", "Name")) {
                if (field.equals("Name")) {
                    assertEquals(1, store.execSql("update ProductSupplier set SupplierCode=null where Id=:Id",
                            Map.of("Id", supplier)));
                }
                assertEquals(2, module.listSelect(select));
                for (var row : module.listTable().rows()) {
                    boolean linked = id.equals(row.get("Id"));
                    assertEquals(linked ? supplier : null, row.get("SupplierId"));
                    assertEquals(linked ? source.get(field) : null, row.get(column));
                }
                checkFilter(module, column, source.get(field), id);
            }
        }
    }
}
