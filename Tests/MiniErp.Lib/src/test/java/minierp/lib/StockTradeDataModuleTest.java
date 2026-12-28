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
        assertEquals(0, new BigDecimal(expected).compareTo((BigDecimal) row.get(field)), field);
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
            assertThrows(UnsupportedOperationException.class, module::post);
            var select = module.moduleDef().selectList().getFirst();
            assertEquals(1, module.listSelect(select));
            assertEquals(24, module.getListFilterDefinitions(select).size());
            assertEquals(33, select.columnTypes().size());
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
}
