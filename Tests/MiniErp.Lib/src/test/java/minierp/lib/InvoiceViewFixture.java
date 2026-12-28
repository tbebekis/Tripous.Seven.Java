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

import org.junit.jupiter.api.BeforeEach;
import tripous.UserContext;
import tripous.data.*;

import static org.junit.jupiter.api.Assertions.*;

/** Registers the invoice views against the fixture database for reports and dashboards. */
abstract class InvoiceViewFixture extends RegistryVersion2Fixture {
    //  ● Fixture
    /** Associates each summary with the private database. */
    @BeforeEach
    void connectViews() {
        var connection = DataRegistry.modules().get("SalesInvoice").connectionName();
        DataRegistry.selectViews().forEach(view -> view.setConnectionName(connection));
    }
    /** Saves two units at a fixed net price and optionally posts or cancels the invoice. */
    void invoice(boolean sale, String date, String currency, boolean post, boolean cancel) throws SQLException {
        var user = new UserContext(context.currentUser(), store().stringResult("select CompanyId from Warehouse where Code='WH-000001'"));
        var def = DataRegistry.modules().get(sale ? "SalesInvoice" : "PurchaseInvoice");
        try (var module = (TradeDataModule) def.create(user)) {
            module.insert();
            var row = module.currentRow();
            row.set("PersonId", store().selectResult("select Id from Person where Code=:Code", null,
                    new SqlParams().add("Code", sale ? "CUST-ACME" : "SUP-HELIOS")));
            row.set("TradeDate", LocalDate.parse(date));
            row.set("CurrencyId", store().selectResult("select Id from Currency where Code=:Code", null,
                    new SqlParams().add("Code", currency)));
            var line = module.getTable("TradeLine").addNewRow();
            line.set("ProductId", store().stringResult("select Id from Product where Code='000003'"));
            line.set("Quantity", BigDecimal.TWO);
            line.set("UnitPrice", new BigDecimal("777"));
            var id = module.commit(true);
            if (post) {
                module.post();
            }
            if (cancel) {
                assertTrue(module.edit(id));
                try (var reversal = module.createInvoiceCancellation(sale ? "SalesCancellation" : "PurchaseCancellation")) {
                    reversal.commit(true);
                    reversal.post();
                }
            }
        }
    }
}
