/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package minierp.lib;

import java.sql.SQLException;

import minierp.common.AccountType;
import minierp.common.NormalBalance;
import org.junit.jupiter.api.Test;
import tripous.Sys;
import tripous.data.*;

import static org.junit.jupiter.api.Assertions.*;

/** Exercises the chart of accounts and the five finance and stock inquiries. */
class RegistryInquiryTest extends RegistryVersion2Fixture {
    //  ● Queries
    /** Checks list metadata, executes a text filter and loads the resulting item. */
    private DataRow query(String name, int rows, int filterCount, String field, String value) throws SQLException {
        var def = DataRegistry.modules().get(name);
        def.checkDescriptor();
        assertEquals(name.equals("Account"), def.table().isUiVisible());
        for (var item : def.table().fields()) {
            if (item.lookupSource() != null && !item.lookupSource().isBlank()) {
                assertNotNull(DataRegistry.lookups().find(item.lookupSource()), item.lookupSource());
            }
            if (item.locator() != null && !item.locator().isBlank()) {
                assertNotNull(DataRegistry.locators().find(item.locator()), item.locator());
            }
        }
        try (var module = def.create(context)) {
            var select = def.selectList().getFirst();
            assertEquals(rows, module.listSelect(select), name);
            if (name.equals("FinanceMovement") || name.equals("StockMovement")) {
                assertEquals("tester", module.listTable().rows().getFirst().get("CreatedBy"));
            }
            var tblList = module.listTable();
            assertEquals(select.columnTypes().size(), tblList.columns().size(), name);
            for (var column : select.columnTypes().keySet()) {
                assertNotNull(tblList.findColumn(column), column);
            }
            var filters = module.getListFilterDefinitions(select);
            assertEquals(filterCount, filters.size(), name);
            for (var filter : filters) {
                assertNotNull(tblList.findColumn(filter.fieldName()), filter.fieldName());
            }
            var selected = new SqlFilterDefs();
            selected.add(filters.get(field).setValue(value));
            assertTrue(module.listSelect(select, selected) > 0, name);
            for (var row : module.listTable().rows()) {
                assertEquals(value, row.get(field), name);
            }
            assertTrue(module.edit(module.listTable().rows().getFirst().get("Id")), name);
            return module.currentRow();
        }
    }

    //  ● Accounts
    /** Saves a posting account under an existing parent and checks both enum projections. */
    @Test
    void account() throws SQLException {
        var parent = query("Account", 21, 8, "Code", "10");
        assertEquals("Assets", parent.get("Name"));
        try (var module = DataRegistry.modules().get("Account").create(context)) {
            module.insert();
            var row = module.currentRow();
            row.set("Code", "10-TEST");
            row.set("Name", "Test account");
            row.set("ParentAccountId", parent.get("Id"));
            row.set("AccountTypeId", AccountType.Asset.value());
            row.set("NormalBalanceId", NormalBalance.Debit.value());
            var id = module.commit(true);
            assertTrue(module.edit(id));
            assertEquals(parent.get("Id"), module.currentRow().get("ParentAccountId"));
            assertTrue(Sys.toBoolean(module.currentRow().get("IsActive")));
            assertTrue(Sys.toBoolean(module.currentRow().get("IsPosting")));
            var select = module.moduleDef().selectList().getFirst();
            var filters = new SqlFilterDefs();
            filters.add(module.getListFilterDefinitions(select).get("Code").setValue("10-TEST"));
            assertEquals(1, module.listSelect(select, filters));
            var saved = module.listTable().rows().getFirst();
            assertEquals("Asset", saved.get("AccountType"));
            assertEquals("Debit", saved.get("NormalBalance"));
        }
    }

    //  ● Inquiries
    /** Reads both ends of a cancellation and the balance's last movement. */
    @Test
    void finance() throws SQLException {
        var store = store();
        store.execSql("""
                insert into FinanceMovement (Id, TradeTypeId, DocumentTypeId, DocumentCode, PersonId,
                    CurrencyId, MovementDate, DocumentDate, Direction, Amount, SourceModule, SourceTable,
                    SourceId, CreatedAt, CreatedBy)
                select M.Id, 1, T.DocumentTypeId, M.Code, T.PersonId, T.CurrencyId, T.TradeDate,
                    T.TradeDate, M.Direction, 100, 'SalesInvoice', 'Trade', T.Id, T.CreatedAt, T.CreatedBy
                from Trade T cross join (
                    select 'sale' as Id, 'SAL-001' as Code, 1 as Direction
                    union all select 'cancel', 'CAN-001', -1
                ) M
                """);
        store.execSql("update FinanceMovement set CancellationMovementId='cancel' where Id='sale'");
        store.execSql("update FinanceMovement set CancelledMovementId='sale' where Id='cancel'");
        store.execSql("""
                insert into FinanceBalance (Id, TradeTypeId, CurrencyId, PersonId, Balance, LastMovementDate, LastMovementId)
                select 'balance', TradeTypeId, CurrencyId, PersonId, 0, MovementDate, Id
                from FinanceMovement where Id='cancel'
                """);
        checkListLink("FinanceBalance", "balance", "LastMovement", "cancel", "CAN-001");
        checkListLink("FinanceMovement", "sale", "CancellationMovement", "cancel", "CAN-001");
        checkListLink("FinanceMovement", "cancel", "CancelledMovement", "sale", "SAL-001");
        var balance = query("FinanceBalance", 1, 13, "TradeType", "Sales");
        assertEquals("CAN-001", balance.get("LastMovement__DocumentCode"));
        var sale = query("FinanceMovement", 2, 25, "DocumentCode", "SAL-001");
        assertEquals("CAN-001", sale.get("CancellationMovement__DocumentCode"));
        var cancellation = query("FinanceMovement", 2, 25, "DocumentCode", "CAN-001");
        assertEquals("SAL-001", cancellation.get("CancelledMovement__DocumentCode"));
        store.execSql("update FinanceBalance set LastMovementId=null");
        try (var module = DataRegistry.modules().get("FinanceBalance").create(context)) {
            assertEquals(1, module.listSelect(module.moduleDef().selectList().getFirst()));
            var row = module.listTable().rows().getFirst();
            assertTrue(row.isNull("LastMovementId"));
            assertEquals("", row.get("LastMovement__DocumentCode"));
        }
    }
    /** Verifies the product, movement and unit snapshot on populated stock tables. */
    @Test
    void stock() throws SQLException {
        var balance = query("StockBalance", 16, 9, "Product__Code", "000001");
        assertEquals("Coffee Machine", balance.get("Product__Name"));
        assertEquals("Piece", balance.get("LastMovement__UnitOfMeasureName"));
        checkListLink("StockBalance", balance.get("Id"), "LastMovement", balance.get("LastMovementId"),
                balance.get("LastMovement__DocumentCode"));
        var movement = query("StockMovement", 16, 23, "Product__Code", "000001");
        assertEquals("Piece", movement.get("UnitOfMeasureName"));
        assertEquals("UnitOfMeasure.Name", DataRegistry.modules().get("StockMovement").table()
                .getField("UnitOfMeasureName").snapshotOf());
        store().execSql("""
                insert into StockReservation (Id, ProductId, WarehouseId, ReservedQuantity, ExecutedQuantity,
                    SourceModule, SourceTable, SourceId, SourceLineId, CreatedAt)
                select 'reservation', ProductId, WarehouseId, 5, 2, 'SalesOrder', 'Trade', 'order', 'line', CreatedAt
                from StockMovement where DocumentCode='OPENING-STOCK-MAIN' and ProductId in
                    (select Id from Product where Code='000001')
                """);
        var reservation = query("StockReservation", 1, 9, "Warehouse__Code", "WH-000001");
        assertEquals("000001", reservation.get("Product__Code"));
    }
}
