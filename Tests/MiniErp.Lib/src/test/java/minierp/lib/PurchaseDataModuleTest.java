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
import java.util.List;
import java.util.Map;

import minierp.common.TradeStatus;
import org.junit.jupiter.api.Test;
import tripous.UserContext;
import tripous.data.*;

import static org.junit.jupiter.api.Assertions.*;

/** Exercises the registered purchase family through its public document actions. */
class PurchaseDataModuleTest extends RegistryVersion2Fixture {
    //  ● Fixture
    /** Creates a two-line order for the sample supplier and warehouse. */
    private PurchaseOrderDataModule order() throws SQLException {
        var user = new UserContext(context.currentUser(), store().stringResult("select CompanyId from Warehouse where Code='WH-000001'"));
        var order = (PurchaseOrderDataModule) DataRegistry.modules().get("PurchaseOrder").create(user);
        order.insert();
        order.currentRow().set("PersonId", store().stringResult("select Id from Person where Code='SUP-HELIOS'"));
        order.currentRow().set("WarehouseId", store().stringResult("select Id from Warehouse where Code='WH-000001'"));
        for (String code : List.of("000001", "000002")) {
            var line = order.getTable("TradeLine").addNewRow();
            line.set("ProductId", store().selectResult("select Id from Product where Code=:Code", null, new SqlParams().add("Code", code)));
            line.set("Quantity", BigDecimal.ONE);
            line.set("UnitPrice", new BigDecimal("77"));
        }
        order.commit(true);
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

    //  ● Purchase pricing
    /** Changes the unit and quantity separately and together, preserving manual prices. */
    @Test
    void repricing() throws SQLException {
        try (var order = order()) {
            var tblLines = order.getTable("TradeLine");
            var product = store().selectResults("""
                    select U.UnitId, P.Id from Product P join ProductUnitOfMeasure U on U.ProductId=P.Id
                    where P.Code='000001' and U.Ratio=12
                    """);
            var params = new SqlParams().add("Id", product.get("Id"));
            store().execSql("update ProductSupplier set LastCost=2 where ProductId=:Id", params);
            var line = tblLines.addNewRow();
            line.set("ProductId", product.get("Id"));
            var piece = line.get("UnitOfMeasureId");
            var box = product.get("UnitId");
            price(line, "2");
            line.set("UnitOfMeasureId", box);
            price(line, "24");
            line.set("UnitPrice", new BigDecimal("77"));
            line.set("Quantity", BigDecimal.TEN);
            line.set("UnitOfMeasureId", piece);
            price(line, "77");
            line.set("UnitPrice", BigDecimal.ZERO);
            line.set("Quantity", BigDecimal.TWO);
            price(line, "2");
            line.fromObject(Map.of("UnitOfMeasureId", box, "Quantity", BigDecimal.ONE));
            price(line, "24");
            line.fromObject(Map.of("UnitOfMeasureId", piece, "UnitPrice", BigDecimal.TEN));
            price(line, "10");
            var second = tblLines.newRow();
            second.set("ProductId", product.get("Id"));
            second.set("UnitPrice", new BigDecimal("321"));
            tblLines.addRow(second);
            price(second, "321");
            var third = tblLines.newRow();
            third.set("ProductId", product.get("Id"));
            third.set("UnitPrice", BigDecimal.ZERO);
            tblLines.addRow(third);
            price(third, "2");
            store().execSql("update ProductSupplier set LastCost=3 where ProductId=:Id", params);
            order.currentRow().set("TradeDate", LocalDate.of(2026, 2, 1));
            price(line, "3");
            price(second, "3");
        }
    }

    //  ● Related documents
    /** Exercises the registered order, delivery, invoice, payment and both reversals. */
    @Test
    void purchaseAndReversal() throws SQLException {
        try (var order = order()) {
            assertFalse(order.canCreateDeliveryNote());
            post(order);
            assertTrue(order.canCreateDeliveryNote());
            try (var delivery = order.createDeliveryNote()) {
                assertFalse(delivery.canCreateInvoice());
                for (var line : delivery.getTable("TradeLine").rows()) {
                    price(line, "77");
                }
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
                    assertTrue(invoice.canCreateSupplierPayment());
                    assertTrue(invoice.canCreateCreditNote());
                    assertTrue(invoice.canCreateCancellation());
                    try (var payment = invoice.createSupplierPayment()) {
                        assertEquals("SupplierPayment", payment.moduleDef().name());
                        payment.commit(true);
                        post(payment);
                        assertFalse(invoice.canCreateSupplierPayment());
                        assertFalse(invoice.canCreateCancellation());
                        assertThrows(IllegalStateException.class, invoice::createCancellation);
                        try (var undo = payment.createCancellation()) {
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
                    assertFalse(invoice.canCreateSupplierPayment());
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
