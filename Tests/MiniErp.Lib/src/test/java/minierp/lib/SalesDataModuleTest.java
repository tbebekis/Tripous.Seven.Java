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
import org.junit.jupiter.api.Test;
import tripous.UserContext;
import tripous.data.*;

import static org.junit.jupiter.api.Assertions.*;

/** Exercises the registered sales family through its public document actions. */
class SalesDataModuleTest extends RegistryVersion2Fixture {
    //  ● Fixture
    /** Opens the sample sales order in its company. */
    private SalesOrderDataModule order() throws SQLException {
        var user = new UserContext(context.currentUser(), store().stringResult("select CompanyId from Warehouse where Code='WH-000001'"));
        var order = (SalesOrderDataModule) DataRegistry.modules().get("SalesOrder").create(user);
        assertTrue(order.edit(store().stringResult("select Id from Trade where Code='DRAFT-SO-SAMPLE-001'")));
        return order;
    }
    /** Posts and reopens the same document. */
    private void post(DocumentDataModule module) throws SQLException {
        var id = module.id();
        module.post();
        assertTrue(module.edit(id));
        assertTrue(module.isPosted());
    }
    /** Checks a price independently of decimal scale. */
    private void price(DataRow line, String expected) {
        assertEquals(0, new BigDecimal(expected).compareTo((BigDecimal) line.get("UnitPrice")), "Expected price " + expected);
    }

    //  ● Sales pricing
    /** Applies quantity breaks, effective dates and price lists while preserving explicit prices on attachment. */
    @Test
    void repricing() throws SQLException {
        try (var order = order()) {
            var tblLines = order.getTable("TradeLine");
            var product = store().stringResult("select Id from Product where Code='000001'");
            var wholesale = store().stringResult("select Id from PriceListType where Code='WHOLESALE'");
            var retail = store().stringResult("select Id from PriceListType where Code='RETAIL'");
            var day = LocalDate.of(2026, 2, 1);
            store().execSql("update PriceList set IsActive=0 where ProductId=:Id", new SqlParams().add("Id", product));
            store().execSql("""
                    insert into PriceList (Id, ProductId, UnitOfMeasureId, PriceListTypeId, MinQuantity, UnitPrice, IsActive)
                    select 'base', Id, PrimaryUnitOfMeasureId, :Type, 1, 200, 1 from Product where Id=:Product
                    """, new SqlParams().add("Type", wholesale).add("Product", product));
            store().execSql("""
                    insert into PriceList (Id, ProductId, UnitOfMeasureId, PriceListTypeId, MinQuantity, UnitPrice, ValidFrom, IsActive)
                    select 'break', Id, PrimaryUnitOfMeasureId, :Type, 5, 180, :Day, 1 from Product where Id=:Product
                    """, new SqlParams().add("Type", wholesale).add("Product", product).add("Day", day));
            store().execSql("""
                    insert into PriceList (Id, ProductId, UnitOfMeasureId, PriceListTypeId, MinQuantity, UnitPrice, IsActive)
                    select 'retail', Id, PrimaryUnitOfMeasureId, :Type, 1, 124, 1 from Product where Id=:Product
                    """, new SqlParams().add("Type", retail).add("Product", product));
            order.currentRow().set("PriceListTypeId", wholesale);
            order.currentRow().set("TradeDate", day);
            var line = tblLines.newRow();
            line.set("ProductId", product);
            line.set("Quantity", BigDecimal.ONE);
            line.set("UnitPrice", new BigDecimal("321"));
            tblLines.addRow(line);
            price(line, "321");
            line.set("Quantity", BigDecimal.TEN);
            price(line, "180");
            order.currentRow().set("TradeDate", day.minusDays(1));
            price(line, "200");
            order.currentRow().set("PriceListTypeId", retail);
            price(line, "100");
            var second = tblLines.newRow();
            second.set("ProductId", product);
            second.set("Quantity", BigDecimal.ONE);
            second.set("UnitPrice", BigDecimal.ZERO);
            tblLines.addRow(second);
            price(second, "100");
            order.currentRow().set("PriceListTypeId", wholesale);
            price(second, "200");
            price(line, "200");
        }
    }

    //  ● Related documents
    /** Exercises the registered order, delivery, invoice, receipt and both reversals. */
    @Test
    void saleAndReversal() throws SQLException {
        try (var order = order()) {
            assertFalse(order.canCreateDeliveryNote());
            post(order);
            assertTrue(order.canCreateDeliveryNote());
            try (var delivery = order.createDeliveryNote()) {
                assertFalse(delivery.canCreateInvoice());
                delivery.commit(true);
                post(delivery);
                assertTrue(order.edit(order.id()));
                assertEquals(TradeStatus.Completed, order.status());
                assertFalse(order.canCreateDeliveryNote());
                assertTrue(delivery.canCreateInvoice());
                assertTrue(delivery.canCreateReturn());
                try (var invoice = delivery.createInvoice()) {
                    invoice.commit(true);
                    post(invoice);
                    assertTrue(delivery.edit(delivery.id()));
                    assertFalse(delivery.canCreateInvoice());
                    assertTrue(invoice.canCreateCustomerReceipt());
                    assertTrue(invoice.canCreateCreditNote());
                    assertTrue(invoice.canCreateCancellation());
                    try (var receipt = invoice.createCustomerReceipt()) {
                        assertEquals("CustomerReceipt", receipt.moduleDef().name());
                        receipt.commit(true);
                        post(receipt);
                        assertFalse(invoice.canCreateCustomerReceipt());
                        assertFalse(invoice.canCreateCancellation());
                        assertThrows(IllegalStateException.class, invoice::createCancellation);
                        try (var undo = receipt.createCancellation()) {
                            undo.commit(true);
                            undo.post();
                        }
                    }
                    assertTrue(invoice.canCreateCancellation());
                    try (var reversal = invoice.createCancellation()) {
                        reversal.commit(true);
                        post(reversal);
                    }
                    assertTrue(invoice.edit(invoice.id()));
                    assertEquals(TradeStatus.Cancelled, invoice.status());
                    assertFalse(invoice.canCreateCustomerReceipt());
                    assertTrue(delivery.edit(delivery.id()));
                    assertTrue(delivery.canCreateInvoice());
                    assertEquals(0, store().integerResult("select count(*) from FinanceBalance where Balance<>0", -1));
                }
            }
        }
    }
    /** Credits affect the partner balance while returns restore the stock and consume the return counter. */
    @Test
    void creditAndReturn() throws SQLException {
        try (var order = order()) {
            post(order);
            try (var delivery = order.createDeliveryNote()) {
                delivery.commit(true);
                post(delivery);
                try (var invoice = delivery.createInvoice()) {
                    invoice.commit(true);
                    post(invoice);
                    try (var credit = invoice.createCreditNote()) {
                        credit.commit(true);
                        post(credit);
                    }
                    assertTrue(invoice.edit(invoice.id()));
                    assertFalse(invoice.canCreateCreditNote());
                    assertFalse(invoice.canCreateCancellation());
                    assertThrows(IllegalStateException.class, invoice::createCreditNote);
                    assertEquals(0, store().integerResult("select count(*) from FinanceBalance where Balance<>0", -1));
                }
                assertTrue(delivery.edit(delivery.id()));
                assertTrue(delivery.canCreateReturn());
                try (var returned = delivery.createReturn()) {
                    returned.commit(true);
                    post(returned);
                }
                assertTrue(delivery.edit(delivery.id()));
                assertFalse(delivery.canCreateReturn());
                assertFalse(delivery.canCreateInvoice());
                assertEquals(4, store().integerResult("select count(*) from StockMovement where SourceTable='TradeLine'", -1));
                assertEquals(0, store().integerResult("""
                        select count(*) from (
                            select ProductId, WarehouseId from StockMovement where SourceTable='TradeLine'
                            group by ProductId, WarehouseId having sum(Direction * PrimaryQuantity)<>0
                        ) S
                        """, -1));
            }
        }
    }
}
