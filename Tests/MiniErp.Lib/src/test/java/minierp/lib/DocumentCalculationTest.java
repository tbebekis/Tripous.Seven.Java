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
import java.util.NoSuchElementException;

import minierp.common.TradeStatus;
import org.junit.jupiter.api.Test;
import tripous.Json;
import tripous.data.*;

import static org.junit.jupiter.api.Assertions.*;

/** Exercises draft replay and inventory operations on the sample sales order. */
class DocumentCalculationTest extends RegistryVersion2Fixture {
    /** Uses a small item tree to observe the order of the calculation hooks. */
    private static final class Order extends DocumentDataModule {
        DataTableEvent change;
        boolean failPosting;
        String warehouseId;

        //  ● Document identity
        /** Resolves the installed sales order type. */
        @Override
        protected String draftDocumentTypeId() throws SQLException {
            return resolveDocumentTypeId("SAL-ORD");
        }
        /** Returns the status field of the trade header. */
        @Override
        protected String statusFieldName() {
            return "TradeStatusId";
        }

        //  ● Calculation
        /** Records the field change before the calculation runs. */
        @Override
        protected void columnChanged(MemTable tbl, DataTableEvent args) {
            if (args.column() != null && !args.column().name().equals("ExternalRef")) {
                change = args;
            }
        }
        /** Marks the returned header with the canonical field name. */
        @Override
        protected void recalculateDraft(DataRow changedRow, String fieldName) {
            if (changedRow != null) {
                assertSame(changedRow, change.row());
                assertEquals(fieldName, change.column().name());
                assertEquals(changedRow.get(fieldName), change.newValue());
            }
            currentRow().set("ExternalRef", fieldName == null ? "all" : fieldName);
        }

        //  ● Stock posting
        /** Selects a sample product independently of detail row ordering. */
        DataRow line() {
            return getTable("TradeLine").rows().stream()
                    .filter(row -> "000001".equals(row.get("ProductCode"))).findFirst().orElseThrow();
        }
        /** Posts a movement and optionally fails after both writes. */
        @Override
        protected void onDocumentPosted(SqlTransactionContext transaction, String code, DataRow type) throws SQLException {
            var warehouse = lockRow(transaction, "Warehouse", warehouseId);
            var balance = lockStockBalance(transaction, line().get("ProductId"), warehouseId);
            applyStockMovement(transaction, code, line(), warehouse, balance, 1, new BigDecimal("3"),
                    new BigDecimal("3.3333"), BigDecimal.TEN, LocalDate.of(2026, 1, 5));
            if (failPosting) {
                throw new IllegalStateException("Inventory rollback");
            }
        }
    }

    //  ● Fixture
    /** Defines the sales order fields used by these tests. */
    @Override
    void registerDescriptors() {
        super.registerDescriptors();
        var def = DataRegistry.addModule("CalculationOrder", "Orders", null, "select Id, Code from Trade");
        var tbl = def.table();
        tbl.setName("Trade");
        tbl.setKeyField("Id");
        tbl.addId();
        tbl.addString("Code", 40);
        tbl.addString("DocumentTypeId", 40);
        tbl.addInteger("TradeTypeId");
        tbl.addInteger("TradeStatusId");
        tbl.addString("ExternalRef", 96);
        var tblLines = tbl.addDetail("TradeLine", "Id", "TradeId");
        tblLines.setKeyField("Id");
        tblLines.addId();
        tblLines.addString("TradeId", 40);
        tblLines.addString("ProductId", 40);
        tblLines.addString("ProductCode", 40);
        tblLines.addString("UnitOfMeasureId", 40);
        tblLines.addString("UnitOfMeasureName", 40);
        tblLines.addDecimal("UnitRatio", null, 4);
        tblLines.addDecimal("Quantity", null, 4);
    }
    /** Initializes a fresh module with a warehouse that has no opening stock. */
    private Order order() throws SQLException {
        var order = new Order();
        order.initialize(DataRegistry.modules().get("CalculationOrder"), context);
        order.warehouseId = store().stringResult("select Id from Warehouse where Code='WH-000003'");
        return order;
    }
    /** Loads the saved draft and its lines. */
    private void load(Order order) throws SQLException {
        assertTrue(order.edit(store().stringResult("select Id from Trade where Code='DRAFT-SO-SAMPLE-001'")));
    }

    //  ● JSON calculation
    /** Replays a changed detail on a fresh module without persisting it. */
    @Test
    void detailChange() throws SQLException {
        try (var client = order(); var server = order()) {
            load(client);
            client.line().set("Quantity", BigDecimal.TEN);
            String key = client.line().get("Id").toString();
            var packet = Json.deserialize(Json.serialize(new JsonDataModule(client)), JsonDataModule.class);
            var result = server.jsonCalculate(packet, "tradeline", "quantity", key.toLowerCase(java.util.Locale.ROOT));
            assertEquals(DataMode.Edit.value(), result.state());
            int index = server.itemTable().indexOfColumn("ExternalRef");
            assertEquals("Quantity", result.tables().getFirst().rows().getFirst().data()[index]);
            assertEquals(0, BigDecimal.TEN.compareTo((BigDecimal) server.line().get("Quantity")));
            assertThrows(IllegalArgumentException.class, () -> server.jsonCalculate(packet, null, null, null));
            try (var reader = order()) {
                load(reader);
                assertEquals(0, BigDecimal.ONE.compareTo((BigDecimal) reader.line().get("Quantity")));
                assertNull(reader.currentRow().get("ExternalRef"));
            }
        }
    }
    /** Supports a header change without a key and a full recalculation of a new draft. */
    @Test
    void newDraft() throws SQLException {
        try (var client = order(); var header = order(); var all = order()) {
            var packet = client.jsonInsert();
            header.jsonCalculate(packet, "Trade", "code", null);
            assertEquals("Code", header.currentRow().get("ExternalRef"));
            assertEquals(DataMode.Insert.value(), all.jsonCalculate(packet, null, null, null).state());
            assertEquals("all", all.currentRow().get("ExternalRef"));
        }
    }
    /** Rejects invalid targets and documents outside the draft workflow. */
    @Test
    void invalidRequests() throws SQLException {
        try (var client = order(); var missing = order(); var unknown = order(); var invalid = order(); var wrong = order()) {
            load(client);
            var packet = new JsonDataModule(client);
            assertThrows(IllegalArgumentException.class, () -> missing.jsonCalculate(packet, "TradeLine", "Quantity", null));
            assertThrows(NoSuchElementException.class, () -> unknown.jsonCalculate(packet, "TradeLine", "Quantity", "missing"));
            assertThrows(IllegalArgumentException.class, () -> invalid.jsonCalculate(packet, "Trade", "Missing", null));
            client.currentRow().set("DocumentTypeId", "other");
            assertThrows(IllegalStateException.class, () -> wrong.jsonCalculate(new JsonDataModule(client), null, null, null));
        }
    }

    /** Ignores deleted lines and refuses to recalculate a posted header. */
    @Test
    void deletedAndPosted() throws SQLException {
        try (var client = order(); var deleted = order(); var posted = order()) {
            load(client);
            var line = client.line();
            String key = line.get("Id").toString();
            client.getTable("TradeLine").deleteRow(line);
            var packet = new JsonDataModule(client);
            assertThrows(NoSuchElementException.class, () -> deleted.jsonCalculate(packet, "TradeLine", "Quantity", key));
            client.currentRow().set("TradeStatusId", TradeStatus.Posted.value());
            assertThrows(IllegalStateException.class, () -> posted.jsonCalculate(new JsonDataModule(client), null, null, null));
        }
    }

    //  ● Inventory
    /** Checks a database decimal independently of JDBC scale. */
    private void checkAmount(DataRow row, String field, String expected) {
        assertEquals(0, new BigDecimal(expected).compareTo(new BigDecimal(row.get(field).toString())), field);
    }
    /** Rolls back a failed post, retries it and clears the resulting balance on the count date. */
    @Test
    void inventory() throws SQLException {
        try (var order = order()) {
            load(order);
            var store = order.store();
            var orderId = order.id();
            var line = order.line();
            var product = line.get("ProductId");
            var params = new SqlParams().add("Warehouse", order.warehouseId);
            String sql = "select * from StockMovement where WarehouseId=:Warehouse";
            order.failPosting = true;
            assertEquals("Inventory rollback", assertThrows(IllegalStateException.class, order::post).getMessage());
            assertNull(store.selectResults(sql, params));
            assertNull(store.selectResults("select * from StockBalance where WarehouseId=:Warehouse", params));
            order.failPosting = false;
            String code = order.post();
            var movement = store.selectResults(sql, params);
            assertEquals(code, movement.get("DocumentCode"));
            assertEquals("TradeLine", movement.get("SourceTable"));
            assertEquals("CalculationOrder", movement.get("SourceModule"));
            assertEquals(context.currentUser().id(), movement.get("CreatedBy"));
            checkAmount(movement, "Quantity", "1");
            checkAmount(movement, "PrimaryQuantity", "3");
            assertEquals(LocalDate.of(2026, 1, 5).atStartOfDay(), movement.get("DocumentDate"));
            assertTrue(order.edit(orderId));
            var countDate = LocalDate.of(2026, 1, 12);
            store.execSql(transaction -> {
                var warehouse = order.lockRow(transaction, "Warehouse", order.warehouseId);
                var balance = order.lockStockBalance(transaction, product, order.warehouseId);
                checkAmount(balance, "AverageUnitCost", "3.3333");
                assertEquals(movement.get("Id"), balance.get("LastMovementId"));
                order.applyStockCountMovement(transaction, "COUNT", order.line(), warehouse, balance, -1,
                        new BigDecimal("3"), "Piece", new BigDecimal("3"), new BigDecimal("9"), countDate);
            });
            var saved = store.selectResults("select * from StockBalance where WarehouseId=:Warehouse", params);
            checkAmount(saved, "PrimaryQuantity", "0");
            checkAmount(saved, "TotalCostAmount", "0");
            checkAmount(saved, "AverageUnitCost", "0");
            var count = store.selectResults("select * from StockMovement where DocumentCode='COUNT'");
            assertEquals(count.get("Id"), saved.get("LastMovementId"));
            assertEquals(countDate.atStartOfDay(), count.get("MovementDate"));
            assertEquals(countDate.atStartOfDay(), count.get("DocumentDate"));
            checkAmount(count, "UnitRatio", "1");
        }
    }
    /** Rejects a negative quantity or a negative remaining value before writing the movement. */
    @Test
    void negativeStock() throws SQLException {
        assertEquals(new BigDecimal("-1.2346"), DocumentDataModule.roundStockAmount(new BigDecimal("-1.23455")));
        try (var order = order()) {
            load(order);
            try (var transaction = order.store().beginTransactionContext()) {
                var warehouse = order.lockRow(transaction, "Warehouse", order.warehouseId);
                assertThrows(IllegalStateException.class, () -> order.applyStockMovement(transaction, "OUT", order.line(),
                        warehouse, null, -1, BigDecimal.ONE, BigDecimal.ONE, BigDecimal.ONE, LocalDate.now()));
                assertThrows(IllegalStateException.class, () -> order.applyStockMovement(transaction, "OUT", order.line(),
                        warehouse, null, -1, BigDecimal.ZERO, BigDecimal.ONE, BigDecimal.ONE, LocalDate.now(), true));
                assertNull(order.lockStockBalance(transaction, order.line().get("ProductId"), order.warehouseId));
                order.store().execSql(transaction, "update Warehouse set AllowNegativeStock=1 where Id=:Id",
                        new SqlParams().add("Id", order.warehouseId));
                var allowed = order.lockRow(transaction, "Warehouse", order.warehouseId);
                order.applyStockMovement(transaction, "OUT", order.line(), allowed, null, -1,
                        BigDecimal.ONE, BigDecimal.TEN, BigDecimal.TEN, LocalDate.now(), true);
                var balance = order.lockStockBalance(transaction, order.line().get("ProductId"), order.warehouseId);
                checkAmount(balance, "PrimaryQuantity", "-1");
                checkAmount(balance, "TotalCostAmount", "-10");
            }
        }
    }
}
