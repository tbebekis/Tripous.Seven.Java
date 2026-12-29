/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package minierp.remapp;

import java.math.BigDecimal;
import java.net.URI;
import java.net.http.HttpClient;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletionException;
import java.util.concurrent.CompletionStage;

import minierp.webapi.ApiTestHost;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import tripous.SysConfig;
import tripous.data.*;

import static org.junit.jupiter.api.Assertions.*;

/** Checks read-only desktop packets without loading a JavaFX workspace. */
class RemoteReadModelsTest extends ApiTestHost {
    //  ● Fixture
    /** Waits for the remote operation on the test thread. */
    private static <T> T await(CompletionStage<T> operation) {
        return operation.toCompletableFuture().join();
    }
    /** Builds a typed condition just as the desktop filter panel does. */
    private static JsonSelectFilter filter(String name, String operator, Object value) {
        var filter = new JsonSelectFilter();
        filter.setName(name);
        filter.setBoolOp("And");
        filter.setConditionOp(operator);
        filter.setValue(value);
        return filter;
    }
    /** Checks the total regardless of the database decimal scale. */
    private static void total(Object value) {
        var amount = assertInstanceOf(Number.class, value);
        assertEquals(0, new BigDecimal("1926.96").compareTo(new BigDecimal(amount.toString())));
    }

    //  ● Packets
    /** Preserves custom titles and rejects missing, extra or malformed results. */
    @Test
    void packets() {
        var packet = new JsonDataTable();
        packet.setName("Summary");
        packet.setColumns(List.of(new JsonDataColumn(new DataColumn<>("Amount", BigDecimal.class, "Invoice total"))));
        packet.setRows(List.of());
        var pair = Map.<String, Object>of("IsSuccess", true, "Tables", List.of(packet, packet));
        try (var tbl = RemoteReadModels.readTables(Map.of("IsSuccess", true, "Tables", List.of(packet)), true).getFirst()) {
            assertEquals("Invoice total", tbl.findColumn("Amount").caption());
            assertEquals(BigDecimal.class, tbl.findColumn("Amount").type());
        }
        assertThrows(IllegalStateException.class, () -> RemoteReadModels.readTables(pair, true));
        assertThrows(IllegalStateException.class, () -> RemoteReadModels.readTables(Map.of("IsSuccess", true), false));
        assertThrows(IllegalStateException.class, () ->
                RemoteReadModels.readTables(Map.of("IsSuccess", true, "Tables", List.of()), true));
        var error = assertThrows(IllegalStateException.class, () ->
                RemoteReadModels.readTables(Map.of("IsSuccess", false, "ErrorText", "Rejected"), false));
        assertEquals("Rejected", error.getMessage());
        var broken = new JsonDataTable();
        broken.setName("Invalid");
        broken.setColumns(List.of(new JsonDataColumn(new DataColumn<>("Wrong", String.class))));
        var row = new JsonDataRow();
        row.setState(DataRowState.Unchanged.value());
        row.setData(new Object[] {"extra", "value"});
        broken.setRows(List.of(row));
        assertThrows(IllegalArgumentException.class, () ->
                RemoteReadModels.readTables(Map.of("IsSuccess", true, "Tables", List.of(packet, broken)), false));
        broken.setRows(List.of());
        broken.columns().getFirst().setDataType(-1);
        assertThrows(IllegalStateException.class, () ->
                RemoteReadModels.readTables(Map.of("IsSuccess", true, "Tables", List.of(packet, broken)), false));
    }

    //  ● HTTPS
    /** Reads all dashboard tables before and after the first posted invoice. */
    private static void dashboard(WebApiClient api, boolean posted) {
        var tables = await(RemoteReadModels.dashboardAsync(api));
        try {
            assertEquals(List.of("InvoiceTotals", "StockValue", "FinanceBalances", "TopCustomers", "TopSuppliers",
                    "StockSnapshot", "Metrics"), tables.stream().map(DataTable::name).toList());
            var tblInvoices = tables.getFirst();
            assertEquals(Long.class, tblInvoices.findColumn("DocumentCount").type());
            // SQLite supplies a concrete REAL type only after the aggregate returns a row.
            assertEquals(posted ? Double.class : BigDecimal.class, tblInvoices.findColumn("TotalAmount").type());
            assertEquals(posted ? 1 : 0, tblInvoices.rowCount());
            var sales = tables.getLast().findRow("Metric", "Sales");
            assertInstanceOf(BigDecimal.class, sales.get("Amount"));
            if (posted) {
                total(tblInvoices.rows().getFirst().get("TotalAmount"));
                total(tables.get(3).rows().getFirst().get("TotalAmount"));
                total(sales.get("Amount"));
            } else {
                assertEquals(0, BigDecimal.ZERO.compareTo((BigDecimal) sales.get("Amount")));
            }
        } finally {
            tables.forEach(DataTable::close);
        }
    }
    /** Checks date bounds, currency, numeric operators, empty schemas and rejected requests. */
    private static void views(WebApiClient api) {
        var filters = new JsonSelectFilters();
        filters.add(filter("CurrencyCode", "Equal", "EUR"));
        filters.add(filter("FromDate", "GreaterOrEqual", LocalDate.of(2026, 4, 1)));
        filters.add(filter("ToDate", "LessOrEqual", LocalDate.of(2026, 4, 1)));
        try (var tbl = await(RemoteReadModels.selectViewAsync(api, "SalesByMonth", filters))) {
            assertEquals("SalesByMonth", tbl.name());
            assertEquals(1, tbl.rowCount());
            assertEquals("2026-04", tbl.rows().getFirst().get("YearMonth"));
            total(tbl.rows().getFirst().get("TotalAmount"));
        }
        filters.getFirst().setValue("USD");
        try (var tbl = await(RemoteReadModels.selectViewAsync(api, "SalesByMonth", filters))) {
            assertEquals(0, tbl.rowCount());
        }
        filters.clear();
        filters.add(filter("FromDate", "GreaterOrEqual", LocalDate.of(2026, 4, 2)));
        try (var tbl = await(RemoteReadModels.selectViewAsync(api, "SalesByMonth", filters))) {
            assertEquals(0, tbl.rowCount());
        }
        filters.clear();
        filters.add(filter("TotalAmount", "LessOrEqual", new BigDecimal("1900")));
        try (var tbl = await(RemoteReadModels.selectViewAsync(api, "SalesByCustomer", filters))) {
            assertEquals(0, tbl.rowCount());
            assertEquals(BigDecimal.class, tbl.findColumn("TotalAmount").type());
        }
        try (var tbl = await(RemoteReadModels.selectViewAsync(api, "SalesByCustomer", null))) {
            assertEquals("CUST-ACME", tbl.rows().getFirst().get("PartnerCode"));
            total(tbl.rows().getFirst().get("TotalAmount"));
        }
        for (String name : List.of("PurchasesBySupplier", "PurchasesByMonth")) {
            try (var tbl = await(RemoteReadModels.selectViewAsync(api, name, null))) {
                assertEquals(name, tbl.name());
                assertEquals(0, tbl.rowCount());
            }
        }
        for (String name : List.of("Missing", "SalesByMonth")) {
            var error = assertThrows(CompletionException.class, () -> await(RemoteReadModels.selectViewAsync(api, name, filters)));
            assertInstanceOf(IllegalStateException.class, error.getCause());
        }
    }
    /** Runs both operations in an authenticated session against a disposable SQLite database. */
    @Test
    @Timeout(75)
    void session() throws Exception {
        var path = folder.resolve("test.p12");
        var context = tls(path);
        String password = UUID.randomUUID().toString();
        SysConfig.setAppFolderPath(folder);
        try (var server = host(path).run("--minierp.load-sample-data=true",
                "--minierp.connection-string=Data Source=" + folder.resolve("views.db3"),
                "--minierp.bootstrap.user-name=tester", "--minierp.bootstrap.full-name=Test User",
                "--minierp.bootstrap.password=" + password);
             var http = HttpClient.newBuilder().sslContext(context).build()) {
            var root = URI.create("https://127.0.0.1:" + server.getEnvironment().getRequiredProperty("local.server.port"));
            var api = new WebApiClient(http, root);
            assertTrue(await(api.signInAsync("tester", password)));
            dashboard(api, false);
            postInvoice(new SqlStore(Db.getDefaultConnectionInfo()));
            dashboard(api, true);
            views(api);
            await(api.signOutAsync());
            assertThrows(CompletionException.class, () -> await(RemoteReadModels.dashboardAsync(api)));
        } finally {
            SysConfig.setAppFolderPath(null);
        }
    }
}
