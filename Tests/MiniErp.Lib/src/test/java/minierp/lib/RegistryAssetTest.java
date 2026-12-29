/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package minierp.lib;

import java.math.BigDecimal;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.UUID;

import minierp.common.AssetStatus;
import org.junit.jupiter.api.Test;
import tripous.UserContext;
import tripous.data.*;

import static org.junit.jupiter.api.Assertions.*;

/** Exercises asset registration, acquisition and depreciation history against SQLite. */
class RegistryAssetTest extends RegistryVersion2Fixture {
    //  ● List and item
    /** Filters the sample assets and loads the product supplier reference. */
    @Test
    void listAndSupplier() throws SQLException {
        var def = DataRegistry.modules().get("Asset");
        def.checkDescriptor();
        assertEquals("AssetProductSupplier", def.table().getField("SupplierId").lookupSource());
        assertEquals("JournalEntry", def.table().details().get("AssetDepreciationLine").getField("JournalEntryId").lookupSource());
        try (var module = def.create(context)) {
            assertInstanceOf(AssetDataModule.class, module);
            var select = def.selectList().getFirst();
            assertEquals(2, module.listSelect(select));
            assertEquals(25, select.columnTypes().size());
            for (String column : select.columnTypes().keySet()) {
                assertNotNull(module.listTable().findColumn(column), column);
            }
            var filters = module.getListFilterDefinitions(select);
            assertEquals(19, filters.size());
            var selected = new SqlFilterDefs();
            selected.add(filters.get("AssetStatus").setValue("Active"));
            selected.add(filters.get("SerialNumber").setValue("QA-LAPTOP-001"));
            assertEquals(1, module.listSelect(select, selected));
            var row = module.listTable().rows().getFirst();
            assertEquals("tester", row.get("CreatedBy"));
            assertNotNull(row.get("DepreciationMethod__Name"));
            assertTrue(module.edit(row.get("Id")));
            assertEquals("LAP-14", module.currentRow().get("Supplier__SupplierCode"));
        }
    }
    /** Persists a new asset with the next number, draft status and supplied book value. */
    @Test
    void acquisition() throws SQLException {
        var store = store();
        try (var module = DataRegistry.modules().get("Asset").create(context)) {
            module.insert();
            var row = module.currentRow();
            row.set("Name", "Printer");
            row.set("AssetCategoryId", store.stringResult("select Id from AssetCategory"));
            row.set("DepreciationMethodId", store.stringResult("select Id from AssetDepreciationMethod"));
            row.set("UsefulLifeMonths", 36);
            row.set("AcquisitionDate", LocalDate.of(2026, 12, 1));
            row.set("AcquisitionCost", new BigDecimal("500"));
            row.set("BookValue", new BigDecimal("475.4321"));
            var id = module.commit(true);
            assertTrue(module.edit(id));
            assertEquals("AST-000003", module.currentRow().get("Code"));
            assertEquals(AssetStatus.Draft.value(), module.currentRow().get("StatusId"));
            assertEquals(context.currentUser().id(), module.currentRow().get("CreatedBy"));
            assertEquals(new BigDecimal("475.4321"), module.currentRow().get("BookValue"));
        }
    }

    //  ● Depreciation history
    /** Verifies that a second user can edit an old line and create new lines with a shared UTC timestamp. */
    @Test
    void audit() throws SQLException {
        var def = DataRegistry.modules().get("Asset");
        var accounts = new AppUserAccounts(Db.getConnectionInfo(def.connectionName()));
        String password = UUID.randomUUID() + "Aa1!";
        accounts.createUser(context, "editor", "Second User", password);
        var editor = accounts.authenticate("editor", password);
        String id = store().stringResult("select Id from Asset where SerialNumber='QA-LAPTOP-001'");
        var date = LocalDate.of(2026, 7, 1);
        LocalDateTime created;
        try (var module = def.create(context)) {
            assertTrue(module.edit(id));
            var line = module.getTable("AssetDepreciationLine").addEmptyRow();
            line.set("DepreciationDate", date);
            line.set("CreatedBy", editor.id());
            line.set("CreatedAt", date.atStartOfDay());
            module.commit(true);
            assertTrue(module.edit(id));
            var saved = module.getTable("AssetDepreciationLine").rows().getFirst();
            created = assertInstanceOf(LocalDateTime.class, saved.get("CreatedAt"));
            assertNotEquals(date.atStartOfDay(), created);
            assertEquals(context.currentUser().id(), saved.get("CreatedBy"));
        }
        try (var module = def.create(new UserContext(editor))) {
            assertTrue(module.edit(id));
            var tblLines = module.getTable("AssetDepreciationLine");
            tblLines.rows().getFirst().set("Remarks", "Reviewed");
            for (int month = 1; month <= 2; month++) {
                var line = tblLines.addEmptyRow();
                line.set("DepreciationDate", date.plusMonths(month));
                line.set("DepreciationAmount", BigDecimal.TEN);
            }
            var before = LocalDateTime.now(ZoneOffset.UTC).minusSeconds(1);
            module.commit(true);
            var after = LocalDateTime.now(ZoneOffset.UTC).plusSeconds(1);
            assertTrue(module.edit(id));
            assertEquals(editor.id(), module.currentRow().get("ModifiedBy"));
            assertEquals(context.currentUser().id(), module.currentRow().get("CreatedBy"));
            var rows = module.getTable("AssetDepreciationLine").rows();
            assertEquals(3, rows.size());
            var original = rows.stream().filter(row -> date.equals(row.get("DepreciationDate"))).findFirst().orElseThrow();
            assertEquals("Reviewed", original.get("Remarks"));
            assertEquals(created, original.get("CreatedAt"));
            assertEquals(context.currentUser().id(), original.get("CreatedBy"));
            var added = rows.stream().filter(row -> row != original).toList();
            var stamp = assertInstanceOf(LocalDateTime.class, added.getFirst().get("CreatedAt"));
            assertTrue(stamp.isAfter(before) && stamp.isBefore(after));
            for (var line : added) {
                assertEquals(stamp, line.get("CreatedAt"));
                assertEquals(editor.id(), line.get("CreatedBy"));
                assertNull(line.get("JournalEntryId"));
            }
        }
    }
}
