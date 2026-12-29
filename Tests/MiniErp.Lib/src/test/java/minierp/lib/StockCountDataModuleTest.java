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

import minierp.common.TradeStatus;
import minierp.common.TradeType;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tripous.Json;
import tripous.data.*;

import static org.junit.jupiter.api.Assertions.*;

/** Exercises physical counts and primary-unit checks against the sample SQLite inventory. */
class StockCountDataModuleTest extends RegistryVersion2Fixture {
    private String warehouse;
    private DataRow product;

    //  ● Fixture
    /** Chooses the sample coffee machine with a twelve-piece alternative unit. */
    @BeforeEach
    void prepareCount() throws SQLException {
        warehouse = store().stringResult("select Id from Warehouse where Code='WH-000001'");
        product = store().selectResults("""
                select P.Id, P.PrimaryUnitOfMeasureId, U.UnitId from Product P
                join ProductUnitOfMeasure U on U.ProductId=P.Id where P.Code='000001' and U.Ratio=12
                """);
    }
    /** Opens the registered count module. */
    private StockCountDataModule count() throws SQLException {
        return assertInstanceOf(StockCountDataModule.class, DataRegistry.modules().get("StockCount").create(context));
    }
    /** Starts a count for the selected warehouse. */
    private DataRow draft(StockCountDataModule module, int quantity) throws SQLException {
        module.insert();
        module.currentRow().set("WarehouseId", warehouse);
        var line = module.getTable("StockCountLine").addNewRow();
        line.set("ProductId", product.get("Id"));
        line.set("CountedQuantity", BigDecimal.valueOf(quantity));
        return line;
    }
    /** Compares decimal values regardless of storage type or scale. */
    private void amount(DataRow row, String field, String expected) {
        assertEquals(0, new BigDecimal(expected).compareTo(new BigDecimal(row.get(field).toString())), field);
    }
    /** Reads the balance of the sample product. */
    private DataRow balance() throws SQLException {
        return store().selectResults("select * from StockBalance where WarehouseId=:Warehouse and ProductId=:Product",
                new SqlParams().add("Warehouse", warehouse).add("Product", product.get("Id")));
    }
    /** Serializes a draft as sent by a remote client. */
    private JsonDataModule packet(StockCountDataModule module) {
        return Json.deserialize(Json.serialize(new JsonDataModule(module)), JsonDataModule.class);
    }
    /** Reads the next final count number. */
    private int nextNumber() throws SQLException {
        return store().integerResult("select NextNumber from " + DbConfig.sysNumberSeriesTableName()
                + " where Code='StockCount'", -1);
    }

    //  ● Drafts
    /** Verifies registration, warehouse selection, prefilled rows and snapshot refresh. */
    @Test
    void snapshots() throws SQLException {
        try (var module = count()) {
            module.insert();
            var row = module.currentRow();
            assertEquals(TradeType.Warehouse.value(), row.get("TradeTypeId"));
            assertEquals(LocalDate.now(), row.get("CountDate"));
            assertEquals(store().stringResult("select Id from DocumentType where Code='STK-CNT'"), row.get("DocumentTypeId"));
            var tblLines = module.getTable("StockCountLine");
            assertEquals(warehouse, row.get("WarehouseId"));
            row.set("WarehouseId", null);
            assertFalse(module.canAddDetailLine(tblLines));
            row.set("WarehouseId", warehouse);
            assertTrue(module.canAddDetailLine(tblLines));
            assertThrows(IllegalStateException.class, () -> module.commit(true));
            var line = tblLines.newRow();
            line.set("ProductId", product.get("Id"));
            tblLines.addRow(line);
            amount(line, "SystemQuantity", "100");
            amount(line, "UnitCost", "175");
            row.set("WarehouseId", store().stringResult("select Id from Warehouse where Code='WH-000002'"));
            amount(line, "SystemQuantity", "10");
            line.set("CountedQuantity", new BigDecimal("8.12345"));
            line.set("UnitCost", BigDecimal.TWO);
            amount(line, "DifferenceQuantity", "-1.8766");
            amount(line, "DifferenceCostAmount", "-3.7532");
            module.commit(true);
            var select = module.moduleDef().selectList().getFirst();
            assertEquals(1, module.listSelect(select));
            assertEquals(14, module.getListFilterDefinitions(select).size());
            assertEquals(21, select.columnTypes().size());
        }
    }
    /** Exercises both list references with a linked pair of saved counts. */
    @Test
    void relatedCounts() throws SQLException {
        try (var first = count(); var second = count()) {
            draft(first, 9);
            var original = first.commit(true);
            draft(second, 10);
            var reversal = second.commit(true);
            var params = new SqlParams().add("Original", original).add("Reversal", reversal);
            store().execSql("update StockCount set CancellationDocumentId=:Reversal where Id=:Original", params);
            store().execSql("update StockCount set CancelledDocumentId=:Original where Id=:Reversal", params);
            checkListLink("StockCount", original, "CancellationDocument", reversal, second.currentRow().get("Code"));
            checkListLink("StockCount", reversal, "CancelledDocument", original, first.currentRow().get("Code"));
        }
    }
    /** Rejects duplicate products and negative counts or prices. */
    @Test
    void invalidDraft() throws SQLException {
        try (var module = count()) {
            var line = draft(module, -1);
            assertThrows(IllegalStateException.class, () -> module.commit(true));
            line.set("CountedQuantity", BigDecimal.ONE);
            line.set("UnitCost", BigDecimal.ONE.negate());
            assertThrows(IllegalStateException.class, () -> module.commit(true));
            line.set("UnitCost", BigDecimal.ONE);
            module.getTable("StockCountLine").addNewRow().set("ProductId", product.get("Id"));
            assertThrows(IllegalStateException.class, () -> module.commit(true));
        }
    }

    //  ● Primary units
    /** CS-0145 rejects a supplied pack of twelve instead of interpreting five packs as five pieces. */
    @Test
    void remoteAlternativeUnit() throws SQLException {
        try (var client = count(); var server = count()) {
            var line = draft(client, 5);
            line.set("UnitOfMeasureId", product.get("UnitId"));
            var data = packet(client);
            var error = assertThrows(IllegalStateException.class, () -> server.jsonCommit(data));
            assertTrue(error.getMessage().contains("primary unit"), error.getMessage());
            assertEquals(0, store().integerResult("select count(*) from StockCount", -1));
            assertEquals(0, store().integerResult("select count(*) from StockCountLine", -1));
            amount(balance(), "PrimaryQuantity", "100");
        }
    }
    /** Accepts a primary unit and initializes a missing remote snapshot without converting the count. */
    @Test
    void remotePrimaryUnit() throws SQLException {
        for (boolean missing : new boolean[] { false, true }) {
            try (var client = count(); var server = count(); var calculator = count()) {
                var line = draft(client, 5);
                if (missing) {
                    line.set("UnitOfMeasureId", null);
                    line.set("SystemQuantity", BigDecimal.ZERO);
                }
                calculator.jsonCalculate(packet(client), null, null, null);
                amount(calculator.getTable("StockCountLine").rows().getFirst(), "DifferenceQuantity", "-95");
                server.jsonCommit(packet(client));
                var saved = server.getTable("StockCountLine").rows().getFirst();
                assertEquals(product.get("PrimaryUnitOfMeasureId"), saved.get("UnitOfMeasureId"));
                amount(saved, "SystemQuantity", "100");
                amount(saved, "CountedQuantity", "5");
                amount(saved, "DifferenceQuantity", "-95");
            }
        }
    }
    /** CS-0145 also protects drafts saved before the primary-unit check was introduced. */
    @Test
    void legacyDraft() throws SQLException {
        checkInvalidStoredUnit(false);
    }
    /** A later product change also invalidates a previously correct count. */
    @Test
    void changedUnit() throws SQLException {
        checkInvalidStoredUnit(true);
    }
    /** Checks that a unit mismatch at posting rolls back status, numbering and inventory. */
    private void checkInvalidStoredUnit(boolean changeProduct) throws SQLException {
        try (var module = count()) {
            draft(module, 5);
            var id = module.commit(true);
            var code = module.currentRow().get("Code");
            var params = new SqlParams().add("Unit", product.get("UnitId")).add("Product", product.get("Id"));
            if (changeProduct) {
                store().execSql("update Product set PrimaryUnitOfMeasureId=:Unit where Id=:Product", params);
            } else {
                store().execSql("update StockCountLine set UnitOfMeasureId=:Unit where ProductId=:Product", params);
                assertTrue(module.edit(id));
            }
            int next = nextNumber();
            var error = assertThrows(IllegalStateException.class, module::post);
            assertTrue(error.getMessage().contains("primary unit"), error.getMessage());
            assertEquals(next, nextNumber());
            assertEquals(code, store().stringResult("select Code from StockCount"));
            assertEquals(TradeStatus.Draft.value(), store().integerResult("select StatusId from StockCount", -1));
            assertEquals(0, store().integerResult("select count(*) from StockMovement where SourceModule='StockCount'", -1));
            amount(balance(), "PrimaryQuantity", "100");
        }
    }

    //  ● Posting
    /** Positive adjustments use the entered cost and shortages use the locked average. */
    @Test
    void adjustments() throws SQLException {
        var date = LocalDate.of(2026, 11, 12);
        try (var module = count()) {
            var line = draft(module, 105);
            module.currentRow().set("CountDate", date);
            line.set("UnitCost", new BigDecimal("70"));
            module.commit(true);
            var code = module.post();
            assertTrue(code.startsWith("SC-"));
            var stock = balance();
            amount(stock, "PrimaryQuantity", "105");
            amount(stock, "TotalCostAmount", "17850");
            amount(stock, "AverageUnitCost", "170");
            var movement = store().selectResults("select * from StockMovement where Id=:Id",
                    new SqlParams().add("Id", stock.get("LastMovementId")));
            assertEquals(code, movement.get("DocumentCode"));
            assertEquals("StockCountLine", movement.get("SourceTable"));
            assertEquals(product.get("PrimaryUnitOfMeasureId"), movement.get("UnitOfMeasureId"));
            assertTrue(movement.get("MovementDate").toString().startsWith(date.toString()));
            assertTrue(movement.get("DocumentDate").toString().startsWith(date.toString()));
            amount(movement, "Direction", "1");
            amount(movement, "UnitRatio", "1");
            amount(movement, "CostAmount", "350");
            var shortage = draft(module, 100);
            shortage.set("UnitCost", BigDecimal.ONE);
            var id = module.commit(true);
            module.post();
            assertTrue(module.edit(id));
            assertTrue(module.isPosted());
            assertFalse(module.currentRow().isNull("ModifiedAt"));
            var saved = module.getTable("StockCountLine").rows().getFirst();
            amount(saved, "DifferenceQuantity", "-5");
            amount(saved, "UnitCost", "170");
            amount(saved, "DifferenceCostAmount", "-850");
            amount(balance(), "TotalCostAmount", "17000");
        }
    }
    /** A matching count posts without producing a zero-quantity movement. */
    @Test
    void matchingCount() throws SQLException {
        try (var module = count()) {
            var last = balance().get("LastMovementId");
            draft(module, 100);
            module.commit(true);
            module.post();
            assertEquals(last, balance().get("LastMovementId"));
            assertEquals(0, store().integerResult("select count(*) from StockMovement where SourceModule='StockCount'", -1));
        }
    }
    /** A stale second product invalidates the first adjustment and preserves the saved snapshot. */
    @Test
    void staleInventory() throws SQLException {
        try (var module = count()) {
            draft(module, 98);
            var line = module.getTable("StockCountLine").addNewRow();
            var other = store().stringResult("select ProductId from StockBalance where PrimaryQuantity=300");
            assertTrue(other.compareToIgnoreCase(product.get("Id").toString()) > 0);
            line.set("ProductId", other);
            line.set("CountedQuantity", BigDecimal.valueOf(310));
            amount(line, "SystemQuantity", "300");
            store().execSql("update StockBalance set PrimaryQuantity=301 where PrimaryQuantity=300");
            var id = module.commit(true);
            assertTrue(module.edit(id));
            int next = nextNumber();
            var failure = assertThrows(IllegalStateException.class, module::post);
            assertTrue(failure.getMessage().contains("Stock changed"), failure.getMessage());
            assertEquals(next, nextNumber());
            amount(balance(), "PrimaryQuantity", "100");
            assertEquals(0, store().integerResult("select count(*) from StockMovement where SourceModule='StockCount'", -1));
            assertEquals(TradeStatus.Draft.value(), store().integerResult("select StatusId from StockCount", -1));
        }
    }

    //  ● List audit fields
    /** Displays user names in the list and keeps user IDs in the item. */
    @Test
    void auditUsers() throws SQLException {
        try (var module = count()) {
            draft(module, 10);
            checkAuditUsers("StockCount", module.commit(true));
        }
    }
}
