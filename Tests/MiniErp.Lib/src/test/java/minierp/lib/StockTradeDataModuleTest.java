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

import minierp.common.StockTradeOperation;
import minierp.common.TradeStatus;
import minierp.common.TradeType;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tripous.UserContext;
import tripous.data.*;

import static org.junit.jupiter.api.Assertions.*;

/** Exercises stock drafts through the registered module on SQLite. */
class StockTradeDataModuleTest extends RegistryVersion2Fixture {
    private String warehouse;
    private String destination;
    private DataRow product;

    //  ● Fixture
    /** Chooses two warehouses and an item sold in packs of twelve. */
    @BeforeEach
    void prepareStock() throws SQLException {
        var main = store().selectResults("select * from Warehouse where Code='WH-000001'");
        context = new UserContext(context.currentUser(), main.get("CompanyId").toString());
        warehouse = main.get("Id").toString();
        destination = store().stringResult("select Id from Warehouse where Code='WH-000002'");
        product = store().selectResults("""
                select P.Id, P.Code, P.Name, P.PrimaryUnitOfMeasureId, U.UnitId, M.Name as UnitName
                from Product P join ProductUnitOfMeasure U on U.ProductId=P.Id
                join UnitOfMeasure M on M.Id=U.UnitId where U.Ratio=12 and U.IsActive<>0 order by P.Code
                """);
    }
    /** Opens the registered module. */
    private StockTradeDataModule stock() throws SQLException {
        return assertInstanceOf(StockTradeDataModule.class, DataRegistry.modules().get("StockTrade").create(context));
    }
    /** Creates a line using the primary unit. */
    private DataRow addLine(StockTradeDataModule module) {
        var line = module.getTable("StockTradeLine").addNewRow();
        line.set("ProductId", product.get("Id"));
        line.set("Quantity", new BigDecimal("1.23445"));
        line.set("UnitCost", BigDecimal.TWO);
        return line;
    }
    /** Compares decimal values regardless of storage scale. */
    private void amount(DataRow row, String field, String expected) {
        assertEquals(0, new BigDecimal(expected).compareTo(new BigDecimal(row.get(field).toString())), field);
    }

    //  ● Drafts
    /** Checks default warehouse, transfer requirements, snapshots and list projection. */
    @Test
    void transfer() throws SQLException {
        try (var module = stock()) {
            module.insert();
            var row = module.currentRow();
            var tblLines = module.getTable("StockTradeLine");
            assertEquals(warehouse, row.get("WarehouseId"));
            assertEquals(TradeType.Warehouse.value(), row.get("TradeTypeId"));
            assertEquals(StockTradeOperation.Transfer.value(), row.get("OperationTypeId"));
            assertEquals(LocalDate.now(), row.get("DocumentDate"));
            assertEquals(store().stringResult("select Id from DocumentType where Code='STK-TRD'"), row.get("DocumentTypeId"));
            assertFalse(module.canAddDetailLine(tblLines));
            row.set("ToWarehouseId", warehouse.toUpperCase(java.util.Locale.ROOT));
            assertFalse(module.canAddDetailLine(tblLines));
            assertThrows(IllegalStateException.class, () -> module.commit(true));
            row.set("ToWarehouseId", destination);
            assertTrue(module.canAddDetailLine(tblLines));
            assertThrows(IllegalStateException.class, () -> module.commit(true));
            var line = addLine(module);
            line.set("WarehouseId", destination);
            assertThrows(IllegalStateException.class, () -> module.commit(true));
            line.set("WarehouseId", null);
            line.set("UnitOfMeasureId", product.get("UnitId"));
            line.set("Quantity", BigDecimal.TWO);
            line.set("UnitRatio", BigDecimal.ONE);
            line.set("ProductName", "stale");
            module.commit(true);
            line = tblLines.rows().getFirst();
            assertEquals(product.get("Name"), line.get("ProductName"));
            assertEquals(warehouse, line.get("WarehouseId"));
            assertEquals(1, line.get("DisplayOrder"));
            amount(line, "UnitRatio", "12");
            amount(module.currentRow(), "TotalCostAmount", "48");
            assertFalse(module.hasChanges());
            var select = module.moduleDef().selectList().getFirst();
            assertEquals(1, module.listSelect(select));
            assertEquals(26, module.getListFilterDefinitions(select).size());
            assertEquals(35, select.columnTypes().size());
        }
    }
    /** Checks rounding order, alternate units, totals and remote calculations. */
    @Test
    void calculations() throws SQLException {
        try (var module = stock(); var server = stock()) {
            module.insert();
            module.currentRow().set("ToWarehouseId", destination);
            var first = addLine(module);
            assertEquals(product.get("Code"), first.get("ProductCode"));
            assertEquals(product.get("PrimaryUnitOfMeasureId"), first.get("UnitOfMeasureId"));
            amount(first, "PrimaryQuantity", "1.2345");
            amount(first, "CostAmount", "2.469");
            var second = addLine(module);
            second.set("UnitOfMeasureId", product.get("UnitId"));
            assertEquals(product.get("UnitName"), second.get("UnitOfMeasureName"));
            second.set("Quantity", BigDecimal.TWO);
            amount(second, "PrimaryQuantity", "24");
            amount(module.currentRow(), "TotalCostAmount", "50.469");
            first.remove();
            amount(module.currentRow(), "TotalCostAmount", "48");
            second.set("CostAmount", BigDecimal.ZERO);
            server.jsonCalculate(new JsonDataModule(module), null, null, null);
            amount(server.currentRow(), "TotalCostAmount", "48");
            second.remove();
            amount(module.currentRow(), "TotalCostAmount", "0");
        }
    }
    /** Both one-way operations allow line warehouse overrides and reject destinations. */
    @Test
    void oneWay() throws SQLException {
        for (var operation : new StockTradeOperation[] { StockTradeOperation.Receipt, StockTradeOperation.Issue }) {
            try (var module = stock()) {
                module.insert();
                var row = module.currentRow();
                row.set("OperationTypeId", operation.value());
                var tblLines = module.getTable("StockTradeLine");
                assertTrue(module.canAddDetailLine(tblLines));
                var line = addLine(module);
                line.set("WarehouseId", destination);
                row.set("ToWarehouseId", destination);
                assertFalse(module.canAddDetailLine(tblLines));
                assertThrows(IllegalStateException.class, () -> module.commit(true));
                row.set("ToWarehouseId", null);
                line.set("Quantity", BigDecimal.ZERO);
                assertThrows(IllegalStateException.class, () -> module.commit(true));
                line.set("Quantity", BigDecimal.ONE);
                line.set("UnitCost", BigDecimal.ONE.negate());
                assertThrows(IllegalStateException.class, () -> module.commit(true));
                line.set("UnitCost", BigDecimal.ZERO);
                module.commit(true);
                assertEquals(destination, tblLines.rows().getFirst().get("WarehouseId"));
            }
        }
    }
    /** Rechecks active conversions even when a batch bypasses the editor. */
    @Test
    void inactiveConversion() throws SQLException {
        try (var module = stock()) {
            module.insert();
            module.currentRow().set("ToWarehouseId", destination);
            var line = addLine(module);
            line.set("UnitOfMeasureId", product.get("UnitId"));
            store().execSql("update ProductUnitOfMeasure set IsActive=0 where Ratio=12");
            assertThrows(IllegalStateException.class, () -> module.commit(true));
            var result = module.commitBatch(new BatchCommitArgs(null, (args, key) -> false));
            assertEquals(BatchCommitStatus.Failed, result.status());
            assertEquals(0, module.listSelect(module.moduleDef().selectList().getFirst()));
        }
    }
    /** Preserves a prefilled unit on attachment but resets it when selecting another product. */
    @Test
    void changeProduct() throws SQLException {
        try (var module = stock()) {
            module.insert();
            module.currentRow().set("ToWarehouseId", destination);
            var tblLines = module.getTable("StockTradeLine");
            var line = tblLines.newRow();
            line.set("ProductId", product.get("Id"));
            line.set("UnitOfMeasureId", product.get("UnitId"));
            line.set("Quantity", BigDecimal.TWO);
            line.set("UnitCost", BigDecimal.ONE);
            tblLines.addRow(line);
            amount(module.currentRow(), "TotalCostAmount", "24");
            var next = store().selectResults("""
                    select Id, Name, PrimaryUnitOfMeasureId from Product
                    where Id<>:Product and PrimaryUnitOfMeasureId<>:Unit order by Code
                    """, new SqlParams().add("Product", product.get("Id")).add("Unit", product.get("UnitId")));
            line.set("ProductId", next.get("Id"));
            assertEquals(next.get("Name"), line.get("ProductName"));
            assertEquals(next.get("PrimaryUnitOfMeasureId"), line.get("UnitOfMeasureId"));
            amount(line, "UnitRatio", "1");
            amount(module.currentRow(), "TotalCostAmount", "2");
        }
    }

    //  ● Posting
    /** Starts with an empty balance for the test product and disallows negative quantities. */
    private void resetStock() throws SQLException {
        store().execSql("delete from StockBalance where ProductId=:Id", new SqlParams().add("Id", product.get("Id")));
        store().execSql("update Warehouse set AllowNegativeStock=0");
    }
    /** Saves one transaction for posting, with quantity expressed in the selected unit. */
    private void save(StockTradeDataModule module, StockTradeOperation operation, int quantity, int cost, boolean packs)
            throws SQLException {
        module.insert();
        module.currentRow().set("OperationTypeId", operation.value());
        if (operation == StockTradeOperation.Transfer) {
            module.currentRow().set("ToWarehouseId", destination);
        }
        var line = addLine(module);
        if (packs) {
            line.set("UnitOfMeasureId", product.get("UnitId"));
        }
        line.set("Quantity", BigDecimal.valueOf(quantity));
        line.set("UnitCost", BigDecimal.valueOf(cost));
        module.commit(true);
    }
    /** Checks the stored balance and the last movement that produced it. */
    private DataRow balance(String location, String quantity, String total, String average) throws SQLException {
        var row = store().selectResults("select * from StockBalance where ProductId=:Product and WarehouseId=:Warehouse",
                new SqlParams().add("Product", product.get("Id")).add("Warehouse", location));
        amount(row, "PrimaryQuantity", quantity);
        amount(row, "TotalCostAmount", total);
        amount(row, "AverageUnitCost", average);
        return store().selectResults("select * from StockMovement where Id=:Id", new SqlParams().add("Id", row.get("LastMovementId")));
    }
    /** Receipts use the line price. Issues use the resulting weighted average, even for an alternative unit. */
    @Test
    void receiptAndIssue() throws SQLException {
        resetStock();
        try (var module = stock()) {
            save(module, StockTradeOperation.Receipt, 2, 5, true);
            var code = module.post();
            var incoming = balance(warehouse, "24", "120", "5");
            assertEquals(code, incoming.get("DocumentCode"));
            assertEquals("StockTradeLine", incoming.get("SourceTable"));
            amount(incoming, "Direction", "1");
            amount(incoming, "Quantity", "2");
            amount(incoming, "PrimaryQuantity", "24");
            amount(incoming, "UnitRatio", "12");
            save(module, StockTradeOperation.Receipt, 12, 8, false);
            module.post();
            balance(warehouse, "36", "216", "6");
            save(module, StockTradeOperation.Issue, 1, 999, true);
            var id = module.id();
            var issued = module.post();
            var outgoing = balance(warehouse, "24", "144", "6");
            amount(outgoing, "Direction", "-1");
            amount(outgoing, "CostAmount", "72");
            var document = store().selectResults("""
                    select T.TotalCostAmount, T.Code, T.StatusId, T.IsLocked, L.UnitCost, L.CostAmount
                    from StockTrade T join StockTradeLine L on T.Id=L.StockTradeId where T.Id=:Id
                    """, new SqlParams().add("Id", id));
            assertEquals(issued, document.get("Code"));
            amount(document, "StatusId", "2");
            amount(document, "IsLocked", "1");
            amount(document, "UnitCost", "6");
            amount(document, "CostAmount", "72");
            amount(document, "TotalCostAmount", "72");
            save(module, StockTradeOperation.Issue, 24, 0, false);
            module.post();
            balance(warehouse, "0", "0", "0");
        }
    }
    /** Transfers carry the source cost to the destination and count it once in the document. */
    @Test
    void pairedMovements() throws SQLException {
        resetStock();
        try (var module = stock()) {
            save(module, StockTradeOperation.Receipt, 30, 7, false);
            module.post();
            save(module, StockTradeOperation.Transfer, 2, 0, true);
            var code = module.post();
            var source = balance(warehouse, "6", "42", "7");
            var target = balance(destination, "24", "168", "7");
            assertEquals(source.get("SourceId"), target.get("SourceId"));
            amount(source, "Direction", "-1");
            amount(target, "Direction", "1");
            for (var movement : java.util.List.of(source, target)) {
                assertEquals(code, movement.get("DocumentCode"));
                amount(movement, "CostAmount", "168");
                amount(movement, "UnitCost", "7");
            }
            amount(store().selectResults("select * from StockTrade where Code=:Code", new SqlParams().add("Code", code)),
                    "TotalCostAmount", "168");
        }
    }
    /** Returns the next final stock document number. */
    private int nextNumber() throws SQLException {
        return store().integerResult("select NextNumber from " + DbConfig.sysNumberSeriesTableName()
                + " where Code='StockTrade'", -1);
    }
    /** Failure on the incoming half rolls back the outgoing movement, numbering and status before retry. */
    @Test
    void rollbackTransfer() throws SQLException {
        resetStock();
        try (var module = stock()) {
            save(module, StockTradeOperation.Receipt, 10, 4, false);
            module.post();
            save(module, StockTradeOperation.Transfer, 12, 1, false);
            int next = nextNumber();
            var draft = module.currentRow().get("Code");
            assertThrows(IllegalStateException.class, module::post);
            store().execSql("update Warehouse set AllowNegativeStock=1");
            store().execSql("""
                    create trigger reject_incoming before insert on StockMovement when NEW.Direction=1
                    begin select raise(abort, 'Rejected incoming movement'); end
                    """);
            assertThrows(SQLException.class, module::post);
            assertEquals(next, nextNumber());
            balance(warehouse, "10", "40", "4");
            var row = store().selectResults("select * from StockTrade where Id=:Id", new SqlParams().add("Id", module.id()));
            assertEquals(draft, row.get("Code"));
            amount(row, "StatusId", module.currentRow().get("StatusId").toString());
            assertNull(store().selectResults("select * from StockMovement where SourceId=:Id",
                    new SqlParams().add("Id", module.getTable("StockTradeLine").rows().getFirst().get("Id"))));
            store().execSql("drop trigger reject_incoming");
            module.post();
            assertEquals(next + 1, nextNumber());
            balance(warehouse, "-2", "-8", "4");
            balance(destination, "12", "48", "4");
        }
    }
    /** A rounded average of 0.6667 cannot consume 2.0001 from a balance worth 2. */
    @Test
    void negativeValue() throws SQLException {
        resetStock();
        try (var module = stock()) {
            module.insert();
            module.currentRow().set("OperationTypeId", StockTradeOperation.Receipt.value());
            var first = addLine(module);
            first.set("Quantity", BigDecimal.ONE);
            var second = addLine(module);
            second.set("Quantity", BigDecimal.TWO);
            second.set("UnitCost", BigDecimal.ZERO);
            module.commit(true);
            module.post();
            balance(warehouse, "3", "2", "0.6667");
            save(module, StockTradeOperation.Issue, 3, 0, false);
            var failure = assertThrows(IllegalStateException.class, module::post);
            assertEquals("Stock value cannot become negative.", failure.getMessage());
            balance(warehouse, "3", "2", "0.6667");
        }
    }

    //  ● Cancellations
    /** Posts the saved transaction and reloads the original for cancellation. */
    private void postOriginal(StockTradeDataModule source) throws SQLException {
        var id = source.id();
        assertFalse(source.canCreateCancellation());
        source.post();
        assertTrue(source.edit(id));
        assertTrue(source.canCreateCancellation());
    }
    /** Reverses a receipt at its historical cost after a later receipt changed the average. */
    @Test
    void reverseReceipt() throws SQLException {
        resetStock();
        try (var source = stock(); var later = stock()) {
            save(source, StockTradeOperation.Receipt, 2, 4, true);
            postOriginal(source);
            save(later, StockTradeOperation.Receipt, 24, 8, false);
            later.post();
            balance(warehouse, "48", "288", "6");
            store().execSql("update ProductUnitOfMeasure set IsActive=0 where Ratio=12");
            try (var reversal = source.createCancellation(); var competing = source.createCancellation()) {
                assertEquals(DataMode.Insert, reversal.state());
                assertEquals(StockTradeOperation.Issue.value(), reversal.currentRow().get("OperationTypeId"));
                assertEquals(source.id(), reversal.currentRow().get("CancelsStockTradeId"));
                assertEquals(source.currentRow().get("Code"), reversal.currentRow().get("CancelsStockTrade__Code"));
                var line = reversal.getTable("StockTradeLine").rows().getFirst();
                assertEquals(source.getTable("StockTradeLine").rows().getFirst().get("Id"), line.get("SourceStockTradeLineId"));
                amount(line, "UnitRatio", "12");
                amount(reversal.currentRow(), "TotalCostAmount", "96");
                var reversalId = reversal.commit(true);
                competing.commit(true);
                var code = reversal.post();
                checkListLink("StockTrade", source.id(), "CancelledByStockTrade", reversalId, code);
                checkListLink("StockTrade", reversalId, "CancelsStockTrade", source.id(), source.currentRow().get("Code"));
                var movement = balance(warehouse, "24", "192", "8");
                assertEquals(code, movement.get("DocumentCode"));
                amount(movement, "UnitCost", "4");
                amount(movement, "Direction", "-1");
                assertTrue(reversal.edit(reversalId));
                assertFalse(reversal.canCreateCancellation());
                assertThrows(IllegalStateException.class, reversal::createCancellation);
                int next = nextNumber();
                assertThrows(IllegalStateException.class, competing::post);
                assertEquals(next, nextNumber());
                assertThrows(IllegalStateException.class, source::createCancellation);
                assertTrue(source.edit(source.id()));
                assertEquals(TradeStatus.Cancelled, source.status());
                assertFalse(source.canCreateCancellation());
                var row = source.currentRow();
                assertEquals(reversalId, row.get("CancelledByStockTradeId"));
                assertFalse(row.isNull("CancelledAt"));
                assertFalse(row.isNull("CancelledBy"));
                balance(warehouse, "24", "192", "8");
            }
        }
    }
    /** A reversed issue returns its original quantity and cost to the line warehouse. */
    @Test
    void reverseIssue() throws SQLException {
        resetStock();
        try (var source = stock()) {
            save(source, StockTradeOperation.Receipt, 12, 3, false);
            source.getTable("StockTradeLine").rows().getFirst().set("WarehouseId", destination);
            source.commit(true);
            source.post();
            save(source, StockTradeOperation.Issue, 7, 100, false);
            source.getTable("StockTradeLine").rows().getFirst().set("WarehouseId", destination);
            source.commit(true);
            postOriginal(source);
            balance(destination, "5", "15", "3");
            try (var reversal = source.createCancellation()) {
                assertEquals(StockTradeOperation.Receipt.value(), reversal.currentRow().get("OperationTypeId"));
                assertEquals(destination, reversal.getTable("StockTradeLine").rows().getFirst().get("WarehouseId"));
                reversal.commit(true);
                reversal.post();
                amount(balance(destination, "12", "36", "3"), "Direction", "1");
            }
        }
    }
    /** Reverses both transfer movements and rolls them back if the final link cannot be written. */
    @Test
    void reverseTransfer() throws SQLException {
        resetStock();
        try (var source = stock()) {
            save(source, StockTradeOperation.Receipt, 20, 7, false);
            source.post();
            save(source, StockTradeOperation.Transfer, 8, 0, false);
            postOriginal(source);
            try (var reversal = source.createCancellation()) {
                assertEquals(destination, reversal.currentRow().get("WarehouseId"));
                assertEquals(warehouse, reversal.currentRow().get("ToWarehouseId"));
                assertEquals(destination, reversal.getTable("StockTradeLine").rows().getFirst().get("WarehouseId"));
                reversal.commit(true);
                int next = nextNumber();
                store().execSql("""
                        create trigger reject_link before update of CancelledByStockTradeId on StockTrade
                        begin select raise(abort, 'Rejected cancellation link'); end
                        """);
                assertThrows(SQLException.class, reversal::post);
                assertEquals(next, nextNumber());
                balance(warehouse, "12", "84", "7");
                balance(destination, "8", "56", "7");
                store().execSql("drop trigger reject_link");
                var code = reversal.post();
                assertEquals(code, balance(destination, "0", "0", "0").get("DocumentCode"));
                assertEquals(code, balance(warehouse, "20", "140", "7").get("DocumentCode"));
            }
        }
    }
    /** Rejects partial, repeated or altered lines and changes to the header warehouse. */
    @Test
    void invalidReversals() throws SQLException {
        resetStock();
        try (var source = stock()) {
            save(source, StockTradeOperation.Receipt, 2, 4, false);
            var extra = addLine(source);
            extra.set("Quantity", BigDecimal.TWO);
            extra.set("UnitCost", BigDecimal.valueOf(4));
            source.commit(true);
            postOriginal(source);
            int next = nextNumber();
            for (String change : new String[] { "remove", "duplicate", "cost", "quantity", "warehouse", "operation" }) {
                try (var reversal = source.createCancellation()) {
                    var lines = reversal.getTable("StockTradeLine").rows();
                    var line = lines.getFirst();
                    switch (change) {
                        case "remove" -> line.remove();
                        case "duplicate" -> line.set("SourceStockTradeLineId", lines.getLast().get("SourceStockTradeLineId"));
                        case "cost" -> line.set("UnitCost", BigDecimal.ONE);
                        case "quantity" -> line.set("Quantity", BigDecimal.ONE);
                        case "warehouse" -> reversal.currentRow().set("WarehouseId", destination);
                        case "operation" -> reversal.currentRow().set("OperationTypeId", StockTradeOperation.Receipt.value());
                    }
                    reversal.commit(true);
                    assertThrows(IllegalStateException.class, reversal::post, change);
                    assertEquals(next, nextNumber());
                    balance(warehouse, "4", "16", "4");
                }
            }
        }
    }

    //  ● List audit fields
    /** Displays user names in the list and keeps user IDs in the item. */
    @Test
    void auditUsers() throws SQLException {
        try (var module = stock()) {
            save(module, StockTradeOperation.Receipt, 2, 4, false);
            checkAuditUsers("StockTrade", module.id());
        }
    }
}
