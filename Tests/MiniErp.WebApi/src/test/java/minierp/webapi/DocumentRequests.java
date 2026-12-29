/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package minierp.webapi;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

import minierp.common.StockTradeOperation;
import minierp.lib.StockTradeDataModule;
import minierp.lib.TradeDataModule;
import tripous.Json;
import tripous.UserContext;
import tripous.UserLevel;
import tripous.data.*;

import static org.junit.jupiter.api.Assertions.*;

/** Exercises document operations over the authenticated HTTPS connection of the API fixture. */
final class DocumentRequests {
    private final ApiEndpointsTest host;
    private final String access;
    private final SqlStore store;

    //  ● Requests
    /** Sends a document operation and checks its reported outcome. */
    private Map<?, ?> send(String operation, Map<String, ?> params, boolean success) throws Exception {
        return host.operation(access, operation, params, success);
    }
    /** Reads a detached document packet. */
    private JsonDataModule packet(Map<?, ?> result) {
        return Json.deserialize(Json.serialize(result.get("DataModule")), JsonDataModule.class);
    }
    /** Posts by saved identity and checks the assigned code. */
    private void post(String name, String id) throws Exception {
        var result = send("Document.Post", Map.of("ModuleName", name, "Id", id), true);
        assertEquals(id, result.get("Id"));
        assertTrue(result.get("Code") instanceof String code && !code.isBlank());
        String table = DataRegistry.modules().get(name).table().name();
        DataTableDef.validateIdentifier(table);
        assertEquals(result.get("Code"), store.stringResult("select Code from " + table + " where Id=:Id",
                null, new SqlParams().add("Id", id)));
    }
    /** Transforms a stored document without saving the returned draft. */
    private JsonDataModule draft(String source, String id, String target) throws Exception {
        var params = Map.of("ModuleName", source, "Id", id, "TargetModuleName", target);
        var draft = packet(send("Document.Transform", params, true));
        assertEquals(target, draft.name());
        assertEquals(DataMode.Insert.value(), draft.state());
        return draft;
    }
    /** Commits through the ordinary packet operation before posting the new identity. */
    private String saveAndPost(JsonDataModule draft) throws Exception {
        var result = send("DataModule.Commit", Map.of("ModuleName", draft.name(), "DataModule", draft), true);
        String id = assertInstanceOf(String.class, result.get("Id"));
        post(draft.name(), id);
        return id;
    }
    /** Resolves a field position from the packet schema. */
    private int index(JsonDataTable packet, String field) {
        return packet.columns().stream().map(JsonDataColumn::name).toList().indexOf(field);
    }

    //  ● Scenarios
    /** Changes a line price in memory, checks the preview and verifies the stored draft is unchanged. */
    private void calculate(String id) throws Exception {
        var params = Map.of("ModuleName", "SalesOrder", "Id", id);
        var order = packet(send("DataModule.Edit", params, true));
        var unchanged = packet(send("Document.Calculate", Map.of("ModuleName", "SalesOrder", "DataModule", order), true));
        assertEquals(DataMode.Edit.value(), unchanged.state());
        var lines = order.tables().stream().filter(tbl -> tbl.name().equals("TradeLine")).findFirst().orElseThrow();
        var line = lines.rows().getFirst();
        var key = line.data()[index(lines, "Id")];
        int price = index(lines, "UnitPrice");
        Object original = line.data()[price];
        line.data()[price] = 100;
        line.setState(DataRowState.Modified.value());
        var change = Map.of("ModuleName", "SalesOrder", "DataModule", order, "TableName", "TradeLine",
                "FieldName", "UnitPrice", "RowKey", key);
        var preview = packet(send("Document.Calculate", change, true));
        var updated = preview.tables().stream().filter(tbl -> tbl.name().equals("TradeLine")).findFirst().orElseThrow();
        var data = updated.rows().getFirst().data();
        var gross = new BigDecimal(data[index(updated, "GrossAmount")].toString());
        var quantity = new BigDecimal(data[index(updated, "Quantity")].toString());
        assertEquals(0, gross.compareTo(quantity.multiply(BigDecimal.valueOf(100))));
        var saved = packet(send("DataModule.Edit", params, true));
        assertEquals(original, saved.tables().stream().filter(tbl -> tbl.name().equals("TradeLine"))
                .findFirst().orElseThrow().rows().getFirst().data()[price]);
        send("Document.Calculate", Map.of("ModuleName", "SalesOrder", "DataModule", order,
                "TableName", "TradeLine", "FieldName", "UnitPrice", "RowKey", "missing"), false);
    }
    /** Checks access to the target separately from the source. */
    private void denied(String id) throws Exception {
        var target = DataRegistry.modules().get("SalesDeliveryNote");
        var previous = target.securityLevel();
        try {
            target.setSecurityLevel(UserLevel.Admin);
            var result = send("Document.Transform", Map.of("ModuleName", "SalesOrder", "Id", id,
                    "TargetModuleName", target.name()), false);
            assertTrue(result.get("ErrorText").toString().contains("denied"));
        } finally {
            target.setSecurityLevel(previous);
        }
    }
    /** Follows each trade family through delivery, invoicing, settlement and reversal. */
    private void trade(String family, String id, String payment) throws Exception {
        String order = family + "Order";
        String delivery = family + "DeliveryNote";
        String invoice = family + "Invoice";
        post(order, id);
        send("Document.Post", Map.of("ModuleName", order, "Id", id), false);
        if (family.equals("Sales"))
            denied(id);
        send("Document.Transform", Map.of("ModuleName", order, "Id", id, "TargetModuleName", invoice), false);
        String deliveryId = saveAndPost(draft(order, id, delivery));
        draft(delivery, deliveryId, family + "Return");
        String invoiceId = saveAndPost(draft(delivery, deliveryId, invoice));
        draft(invoice, invoiceId, family + "CreditNote");
        String paymentId = saveAndPost(draft(invoice, invoiceId, payment));
        send("Document.Transform", Map.of("ModuleName", invoice, "Id", invoiceId,
                "TargetModuleName", family + "Cancellation"), false);
        saveAndPost(draft(payment, paymentId, payment + "Cancellation"));
        saveAndPost(draft(invoice, invoiceId, family + "Cancellation"));
    }
    /** Prepares an additional purchase order and stock receipt in the same isolated database. */
    private void purchasesAndStock() throws Exception {
        String id = store.stringResult("select Id from " + DbConfig.sysAppUserTableName() + " where UserName='regular'");
        var user = new AppUserAccounts(Db.getDefaultConnectionInfo()).findActiveProfile(id);
        var context = new UserContext(user, SystemSchema.DEFAULT_COMPANY_ID);
        var product = store.stringResult("select Id from Product where Code='000001'");
        try (var order = (TradeDataModule) DataRegistry.createModule("PurchaseOrder", context)) {
            order.insert();
            order.currentRow().set("PersonId", store.stringResult("select Id from Person where Code='SUP-HELIOS'"));
            order.currentRow().set("WarehouseId", store.stringResult("select Id from Warehouse where Code='WH-000001'"));
            var line = order.getTable("TradeLine").addNewRow();
            line.set("ProductId", product);
            line.set("Quantity", BigDecimal.ONE);
            line.set("UnitPrice", new BigDecimal("77"));
            trade("Purchase", order.commit(true).toString(), "SupplierPayment");
        }
        try (var stock = (StockTradeDataModule) DataRegistry.createModule("StockTrade", context)) {
            stock.insert();
            stock.currentRow().set("OperationTypeId", StockTradeOperation.Receipt.value());
            var line = stock.getTable("StockTradeLine").addNewRow();
            line.set("ProductId", product);
            line.set("Quantity", BigDecimal.ONE);
            line.set("UnitCost", BigDecimal.TWO);
            String source = stock.commit(true).toString();
            post("StockTrade", source);
            saveAndPost(draft("StockTrade", source, "StockTrade"));
        }
    }

    //  ● Construction
    /** Uses a regular account to exercise the same API as the desktop client. */
    DocumentRequests(ApiEndpointsTest host, String access, SqlStore store) {
        this.host = host;
        this.access = access;
        this.store = store;
    }

    //  ● Verification
    /** Verifies all fifteen transformations and rejects invalid operation inputs. */
    void verify() throws Exception {
        String id = store.stringResult("select Id from Trade where Code='DRAFT-SO-SAMPLE-001'");
        for (String action : List.of("Calculate", "Post", "Transform"))
            send("Document." + action, Map.of("ModuleName", "Product", "Id", id), false);
        send("Document.Post", Map.of("ModuleName", "SalesOrder", "Id", "missing"), false);
        send("Document.Transform", Map.of("ModuleName", "SalesOrder", "Id", id, "TargetModuleName", " "), false);
        send("Document.Post", Map.of("ModuleName", "SalesOrder", "Id", "\u00A0"), false);
        send("Document.Transform", Map.of("ModuleName", "SalesOrder", "Id", "missing",
                "TargetModuleName", "SalesDeliveryNote"), false);
        calculate(id);
        trade("Sales", id, "CustomerReceipt");
        purchasesAndStock();
    }
}
