/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package minierp.webapi;

import java.math.BigDecimal;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Path;
import java.time.Duration;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import minierp.lib.MiniErpForms;
import minierp.lib.TradeDataModule;
import org.junit.jupiter.api.Test;
import org.springframework.scheduling.config.FixedRateTask;
import org.springframework.scheduling.config.ScheduledTaskHolder;
import tripous.CommandDef;
import tripous.Json;
import tripous.SysConfig;
import tripous.UserContext;
import tripous.UserLevel;
import tripous.data.AppUserAccounts;
import tripous.data.DataColumn;
import tripous.data.DataFieldType;
import tripous.data.DataRegistry;
import tripous.data.DataTable;
import tripous.data.Db;
import tripous.data.DbConfig;
import tripous.data.JsonDataTable;
import tripous.data.SelectViewDef;
import tripous.data.SqlStore;
import tripous.samples.web.TokenResponse;

import static org.junit.jupiter.api.Assertions.*;

/** Exercises a real embedded HTTPS host with an isolated account, certificate and database. */
class ApiEndpointsTest extends ApiTestHost {
    private static final String SPACES = "\u0085\u00A0\u2007\u202F";
    private URI base;
    private HttpClient client;

    //  ● Requests
    /** Checks status and caching without including response bodies or credentials in assertion messages. */
    private String send(String path, String body, int expected, String... headers) throws Exception {
        var request = HttpRequest.newBuilder(base.resolve(path)).timeout(Duration.ofSeconds(15));
        if (body != null)
            request.header("Content-Type", "application/json").POST(HttpRequest.BodyPublishers.ofString(body));
        if (headers.length > 0)
            request.headers(headers);
        var response = client.send(request.build(), HttpResponse.BodyHandlers.ofString());
        assertEquals(expected, response.statusCode(), path);
        assertEquals("no-store", response.headers().firstValue("Cache-Control").orElse(""), path);
        return response.body();
    }
    /** Sends a credential only through the HTTP authorization header. */
    private String authorized(String path, String body, int status, String access) throws Exception {
        return send(path, body, status, "Authorization", "Bearer " + access);
    }
    /** Checks the flat response of a registered operation. */
    private Map<?, ?> select(String access, Object include) throws Exception {
        String body = Json.serialize(Map.of("Id", UUID.randomUUID().toString(), "OperationName", "DataModule.SelectList",
                "ClientType", "Desktop", "Params", Map.of("ModuleName", "SalesOrder", "IncludeSqlLog", include)));
        var result = Json.deserialize(authorized("operations", body, 200, access), Map.class);
        assertEquals(true, result.get("IsSuccess"));
        assertTrue(result.containsKey("Table"));
        return result;
    }

    //  ● Scenarios
    /** Checks local setup restrictions, the installation gate and first sign-in. */
    private TokenResponse install(String password) throws Exception {
        assertTrue(send("startup", null, 200).contains("RequiresConnectionSetup"));
        authorized("startup", null, 401, "invalid");
        send("login/cultures", null, 503);
        send("startup/database", "{}", 400);
        String setup = Json.serialize(Map.of("ServerType", "Sqlite", "ConnectionString", "Data Source=" + folder.resolve("test.db3")));
        send("startup/database", setup, 403, "X-Forwarded-For", "127.0.0.1");
        send("startup/database", setup, 204);
        assertTrue(send("startup", null, 200).contains("RequiresFirstRun"));
        send("login", "{}", 503);
        send("startup/first-account", Json.serialize(Map.of("UserName", "tester", "FullName", "Test", "Password", SPACES)), 400);
        send("startup/first-account", Json.serialize(Map.of("UserName", SPACES, "FullName", "Test", "Password", password)), 400);
        String first = Json.serialize(Map.of("UserName", SPACES + "tester", "FullName", "Δοκιμή" + SPACES, "Password", password));
        send("startup/first-account", first, 403, "Forwarded", "for=127.0.0.1");
        send("startup/first-account", "{}", 400);
        var tokens = Json.deserialize(send("startup/first-account", first, 200), TokenResponse.class);
        send("startup/first-account", first, 409);
        assertTrue(send("startup", null, 200).contains("RequiresLogin"));
        assertTrue(authorized("startup", null, 200, tokens.accessToken()).contains("Ready"));
        return tokens;
    }
    /** Checks culture validation, rejected credentials, rotation and logout. */
    private void login(String password) throws Exception {
        var cultures = Json.deserialize(send("login/cultures", null, 200), String[].class);
        assertTrue(cultures.length > 0);
        send("login", "{", 400);
        send("login", "null", 400);
        send("login", "{\"UserName\":\"tester\",\"Password\":1234}", 400);
        send("refresh", "{\"RefreshToken\":false}", 400);
        send("login", "{\"CultureCode\":\"not-supported\"}", 400);
        send("login", "{\"UserName\":\"tester\",\"Password\":\"wrong\"}", 401);
        send("login", Json.serialize(Map.of("UserName", "tester", "Password", "wrong", "CultureCode", SPACES)), 401);
        String input = Json.serialize(Map.of("UserName", "tester" + SPACES, "Password", password, "CultureCode", cultures[0]));
        var tokens = Json.deserialize(send("login", input, 200), TokenResponse.class);
        assertTrue(tokens.expiresIn() > 0 && tokens.expiresIn() <= 900);
        String refresh = Json.serialize(Map.of("RefreshToken", tokens.refreshToken()));
        var next = Json.deserialize(send("refresh", refresh, 200), TokenResponse.class);
        authorized("startup", null, 401, next.refreshToken());
        authorized("logout", "", 204, next.accessToken());
        authorized("logout", "", 401, next.accessToken());
        authorized("startup", null, 401, tokens.accessToken());
        send("refresh", Json.serialize(Map.of("RefreshToken", next.refreshToken())), 401);
    }
    /** Sends one operation without printing sensitive arguments or the response on failure. */
    Map<?, ?> operation(String access, String name, Map<String, ?> params, boolean success) throws Exception {
        String body = Json.serialize(Map.of("Id", UUID.randomUUID().toString(), "OperationName", name,
                "ClientType", "Desktop", "Params", params));
        var result = Json.deserialize(authorized("operations", body, 200, access), Map.class);
        assertEquals(success, result.get("IsSuccess"), name);
        if (!success)
            assertTrue(result.get("ErrorText") instanceof String error && !error.isBlank(), name);
        return result;
    }
    /** Opens an independent session for the selected test account. */
    private String signIn(String user, String password) throws Exception {
        String input = Json.serialize(Map.of("UserName", user, "Password", password, "CultureCode", "el-GR"));
        return Json.deserialize(send("login", input, 200), TokenResponse.class).accessToken();
    }
    /** Only explicit boolean opt-in by an administrator can enable SQL in a response. */
    private void diagnostics(String god, String regular) throws Exception {
        send("operations", "{}", 401);
        authorized("operations", "{", 400, god);
        assertTrue(authorized("operations", "{}", 200, god).contains("\"IsSuccess\":false"));
        var info = operation(god, "App.ConnectionInfo", Map.of(), true);
        assertEquals("Sqlite", info.get("Provider"));
        assertTrue(info.containsKey("Name") && info.containsKey("CommandTimeout"));
        assertFalse(info.containsKey("ConnectionString"));
        operation(regular, "App.ConnectionInfo", Map.of(), false);
        operation(regular, "App.ToggleLogSql", Map.of(), false);
        assertFalse(select(god, true).containsKey("SqlStatements"));
        assertEquals(true, operation(god, "App.ToggleLogSql", Map.of(), true).get("Enabled"));
        try {
            var result = select(god, true);
            assertTrue(result.get("SqlStatements") instanceof List<?> statements && !statements.isEmpty());
            assertFalse(select(god, "true").containsKey("SqlStatements"));
            assertFalse(select(regular, true).containsKey("SqlStatements"));
        } finally {
            assertEquals(false, operation(god, "App.ToggleLogSql", Map.of(), true).get("Enabled"));
        }
    }
    /** Finds the effective value by setting name in a response scope. */
    private static Object setting(Object entries, String name) {
        for (var entry : (List<?>) entries) {
            var fields = (Map<?, ?>) entry;
            if (name.equals(((Map<?, ?>) fields.get("Definition")).get("Name")))
                return fields.get("Value");
        }
        throw new AssertionError("Missing setting " + name);
    }
    /** Confirms object-shaped packets and scope checks using independent users. */
    private void settings(String god, String regular) throws Exception {
        var changes = Map.of("Scope", "User", "Values", Map.of("Ui.Theme", "Forest", "Ui.OpenDashboardOnStartup", "true"));
        operation(regular, "Settings.Save", Map.of("Changes", Json.serialize(changes)), false);
        operation(regular, "Settings.Save", Map.of("Changes", changes), true);
        var invalidTheme = Map.of("Scope", "User", "Values", Map.of("Ui.Theme", "Unknown"));
        assertEquals("Invalid theme.", operation(regular, "Settings.Save",
                Map.of("Changes", invalidTheme), false).get("ErrorText"));
        var tooLong = Map.of("Scope", "User", "Values", Map.of("Ui.Theme", "x".repeat(513)));
        assertEquals("Invalid value for 'Theme'.", operation(regular, "Settings.Save",
                Map.of("Changes", tooLong), false).get("ErrorText"));
        var packet = (Map<?, ?>) operation(regular, "Settings.Load", Map.of(), true).get("Settings");
        var scopes = (Map<?, ?>) packet.get("Scopes");
        assertFalse(scopes.containsKey("System"));
        assertEquals("Forest", setting(scopes.get("User"), "Ui.Theme"));
        assertEquals("true", setting(scopes.get("User"), "Ui.OpenDashboardOnStartup"));
        var shared = Map.of("Changes", Map.of("Scope", "System", "Values", Map.of("Sales.DefaultQuantity", "2")));
        operation(regular, "Settings.Save", shared, false);
        operation(god, "Settings.Save", shared, true);
        var invalid = Map.of("Scope", "System", "Values", Map.of("Sales.DefaultQuantity", "invalid"));
        operation(god, "Settings.Save", Map.of("Changes", invalid), false);
        var admin = (Map<?, ?>) operation(god, "Settings.Load", Map.of(), true).get("Settings");
        var adminScopes = (Map<?, ?>) admin.get("Scopes");
        assertEquals("2", setting(adminScopes.get("System"), "Sales.DefaultQuantity"));
        assertEquals("false", setting(adminScopes.get("User"), "Ui.OpenDashboardOnStartup"));
    }
    /** Tests the session language, source protection and resource editing permissions. */
    private void translations(String god, String regular, SqlStore store) throws Exception {
        String sql = "select Id from " + DbConfig.sysLangTableName() + " where Code=";
        String english = store.stringResult(sql + "'EN'");
        String greek = store.stringResult(sql + "'EL'");
        var resources = operation(regular, "App.GetStringResources", Map.of(), true);
        assertEquals("el-GR", resources.get("CultureCode"));
        assertEquals("User", resources.get("UserLevel"));
        assertEquals(false, resources.get("CanEditTranslations"));
        assertEquals("Ρυθμίσεις Εφαρμογής", ((Map<?, ?>) resources.get("StringResources")).get("ApplicationSettings"));
        assertEquals(true, operation(god, "App.GetStringResources", Map.of(), true).get("CanEditTranslations"));
        String prefix = "App.ResourceTranslations.";
        var edit = Map.of("LanguageId", greek, "ResKey", "TestKey", "ResValue", "Κείμενο");
        for (String action : List.of("Load", "Save", "Delete"))
            operation(regular, prefix + action, edit, false);
        var data = operation(god, prefix + "Load", Map.of(), true);
        assertTrue(data.get("Table") instanceof Map);
        var languages = (List<?>) data.get("Languages");
        assertEquals(2, languages.size());
        for (var item : languages) {
            var language = (Map<?, ?>) item;
            assertTrue(language.containsKey("ColumnName"));
            assertEquals(english.equals(language.get("LanguageId")), language.get("ReadOnly"));
        }
        for (String id : List.of(english, "missing"))
            operation(god, prefix + "Save", Map.of("LanguageId", id, "ResKey", "TestKey", "ResValue", "x"), false);
        operation(god, prefix + "Save", edit, true);
        var saved = operation(regular, "App.GetStringResources", Map.of(), true);
        assertEquals("Κείμενο", ((Map<?, ?>) saved.get("StringResources")).get("TestKey"));
        operation(god, prefix + "Delete", Map.of("ResKey", "TestKey"), true);
        var deleted = operation(regular, "App.GetStringResources", Map.of(), true);
        assertFalse(((Map<?, ?>) deleted.get("StringResources")).containsKey("TestKey"));
    }
    /** Returns descriptor names in wire order, including any duplicates. */
    private static List<String> names(Object collection) {
        return ((List<?>) collection).stream().map(item -> (String) ((Map<?, ?>) item).get("Name")).toList();
    }
    /** Checks every nested descriptor, including fields, filter values and detail tables. */
    private static void checkExcluded(Object item, Set<String> excluded) {
        if (item instanceof Map<?, ?> object) {
            object.forEach((key, value) -> {
                assertFalse(excluded.contains(key), "Excluded registry property " + key);
                checkExcluded(value, excluded);
            });
        } else if (item instanceof List<?> list) {
            list.forEach(value -> checkExcluded(value, excluded));
        }
    }
    /** Checks the ERP packet, including detail-only references and the current session preferences. */
    private void desktopRegistry(String access, UserLevel level) throws Exception {
        boolean administrative = level == UserLevel.Admin || level == UserLevel.God;
        var response = operation(access, "App.GetDesktopRegistry", Map.of(), true);
        assertEquals(level.name(), response.get("UserLevel"));
        assertEquals(administrative, response.get("CanAdminister"));
        assertEquals(level != UserLevel.God, response.get("OpenDashboard"));
        if (level != UserLevel.God)
            assertEquals("el-GR", response.get("CultureCode"));

        var registry = (Map<?, ?>) response.get("Registry");
        assertEquals(Set.of("Forms", "Modules", "Lookups", "Locators"), registry.keySet());
        var system = Set.of("SysAppUsers", "SysLang", "SysLog", "SysNumberSeries");
        var expected = MiniErpForms.create().stream()
                .filter(form -> administrative || !system.contains(form.name())).toList();
        var modules = expected.stream().map(MiniErpForms.Entry::name).toList();
        assertEquals(modules, names(registry.get("Forms")));
        assertEquals(modules, names(registry.get("Modules")));
        var forms = (List<?>) registry.get("Forms");
        for (int i = 0; i < forms.size(); i++) {
            var form = (Map<?, ?>) forms.get(i);
            var entry = expected.get(i);
            assertEquals(entry.name(), form.get("Module"));
            assertEquals(DataRegistry.modules().get(entry.name()).titleKey(), form.get("TitleKey"));
            assertEquals(entry.isReadOnly(), form.get("IsReadOnly"));
            assertEquals(entry.group(), form.get("Group"));
        }
        var lookups = names(registry.get("Lookups"));
        var locators = names(registry.get("Locators"));
        assertEquals(Set.copyOf(lookups).size(), lookups.size());
        assertEquals(Set.copyOf(locators).size(), locators.size());
        assertEquals(administrative, lookups.contains("UserLevel"));
        assertTrue(lookups.contains("ProductAttributeGroup"));
        assertTrue(locators.contains("PaymentSettlementFinanceMovement"));
        var excluded = Set.of("SqlText", "ConnectionName", "ClassName", "ProviderClassName",
                "DesktopControlClassName", "WebViewName", "WebForm", "Source", "OrderBy", "EnumTypeName",
                "Tag", "Expression", "DefaultValue", "Value", "Value2");
        checkExcluded(registry, excluded);
        var views = response.get("SelectViews");
        checkExcluded(views, excluded);
        assertEquals(administrative
                ? List.of("SalesByCustomer", "SalesByMonth", "PurchasesBySupplier", "PurchasesByMonth")
                : List.of("SalesByCustomer", "SalesByMonth", "PurchasesBySupplier"), names(views));
        assertEquals(names(views).size(), Json.deserialize(Json.serialize(views), SelectViewDef[].class).length);
        var commands = names(response.get("Commands"));
        assertEquals(administrative
                ? List.of("ShowAppFolder", "ApplicationSettings", "ChangePassword", "ToggleLog", "ClearLog",
                        "ToggleCommands", "LogSql", "Logout", "StringResources", "ConnectionInfo")
                : List.of("ShowAppFolder", "ApplicationSettings", "ChangePassword", "ToggleLog", "ClearLog",
                        "ToggleCommands", "Logout"), commands);
        assertEquals(commands.size(), Json.deserialize(Json.serialize(response.get("Commands")), CommandDef[].class).length);
    }
    /** Posts one EUR invoice using the normal document lifecycle. */
    private void postInvoice(SqlStore store) throws Exception {
        var connection = Db.getDefaultConnectionInfo();
        String id = store.stringResult("select Id from " + DbConfig.sysAppUserTableName() + " where UserName='tester'");
        var user = new AppUserAccounts(connection).findActiveProfile(id);
        var context = new UserContext(user, store.stringResult("select CompanyId from Warehouse where Code='WH-000001'"));
        try (var module = (TradeDataModule) DataRegistry.modules().get("SalesInvoice").create(context)) {
            module.insert();
            var row = module.currentRow();
            row.set("PersonId", store.stringResult("select Id from Person where Code='CUST-ACME'"));
            row.set("TradeDate", LocalDate.of(2026, 4, 1));
            row.set("CurrencyId", store.stringResult("select Id from Currency where Code='EUR'"));
            var line = module.getTable("TradeLine").addNewRow();
            line.set("ProductId", store.stringResult("select Id from Product where Code='000003'"));
            line.set("Quantity", BigDecimal.TWO);
            line.set("UnitPrice", new BigDecimal("777"));
            module.commit(true);
            module.post();
        }
    }
    /** Reads the same ordered table packets as a remote client. */
    private JsonDataTable[] tables(String access, String name, Map<String, ?> params) throws Exception {
        var result = operation(access, name, params, true);
        var packets = Json.deserialize(Json.serialize(result.get("Tables")), JsonDataTable[].class);
        for (var packet : packets) {
            try (var tbl = new DataTable()) {
                for (var col : packet.columns()) {
                    var type = Arrays.stream(DataFieldType.values()).filter(item -> item.value() == col.dataType())
                            .findFirst().orElseThrow().getJavaType();
                    tbl.addColumn(new DataColumn<>(col.name(), type));
                }
                packet.rowsTo(tbl);
                assertEquals(packet.rows().size(), tbl.rowCount(), packet.name());
            }
        }
        return packets;
    }
    /** Checks named filters, operator filters, permissions and totals across both read operations. */
    private void readModels(String god, String regular, SqlStore store) throws Exception {
        String execute = "SelectView.Execute";
        var restricted = Map.of("ViewName", "PurchasesByMonth");
        operation(regular, execute, restricted, false);
        assertEquals("PurchasesByMonth", tables(god, execute, restricted)[0].name());
        operation(regular, execute, Map.of("ViewName", "Missing"), false);
        for (var invalid : List.of(Map.of("Unknown", "x"), Map.of("TotalAmount", 5),
                List.of(Map.of("Name", "TotalAmount", "ConditionOp", "Unknown", "Value", 5))))
            operation(regular, execute, Map.of("ViewName", "SalesByCustomer", "Filters", invalid), false);
        assertTrue(tables(regular, "Dashboard.Load", Map.of())[0].rows().isEmpty());
        assertTrue(tables(regular, execute, Map.of("ViewName", "SalesByCustomer"))[0].rows().isEmpty());
        postInvoice(store);
        var filters = Map.of("FromDate", "2026-04-01", "ToDate", "2026-04-01", "CurrencyCode", "EUR");
        var monthly = tables(regular, execute, Map.of("ViewName", "SalesByMonth", "Filters", filters));
        assertEquals(1, monthly.length);
        assertEquals("SalesByMonth", monthly[0].name());
        assertEquals(1, monthly[0].rows().size());
        assertEquals("2026-04", monthly[0].rows().getFirst().data()[0]);
        var usd = Map.of("ViewName", "SalesByMonth", "Filters", Map.of("CurrencyCode", "USD"));
        assertTrue(tables(regular, execute, usd)[0].rows().isEmpty());
        var below = List.of(Map.of("Name", "TotalAmount", "ConditionOp", "LessOrEqual", "Value", 1900));
        assertTrue(tables(regular, execute, Map.of("ViewName", "SalesByCustomer", "Filters", below))[0].rows().isEmpty());
        var sales = tables(regular, execute, Map.of("ViewName", "SalesByCustomer"))[0];
        assertEquals(1, sales.rows().size());
        assertEquals("CUST-ACME", sales.rows().getFirst().data()[0]);
        assertTrue(tables(regular, execute, Map.of("ViewName", "PurchasesBySupplier"))[0].rows().isEmpty());

        var dashboard = tables(regular, "dashboard.load", Map.of());
        assertEquals(List.of("InvoiceTotals", "StockValue", "FinanceBalances", "TopCustomers", "TopSuppliers",
                "StockSnapshot", "Metrics"), Arrays.stream(dashboard).map(JsonDataTable::name).toList());
        for (var packet : List.of(monthly[0], sales, dashboard[0], dashboard[3])) {
            var values = packet.rows().getFirst().data();
            var amount = new BigDecimal(values[values.length - 1].toString());
            assertEquals(0, new BigDecimal("1926.96").compareTo(amount), packet.name());
        }
    }
    /** The next call sees an updated role, including the restriction on resetting God. */
    private void administrator(String access, SqlStore store) throws Exception {
        String table = DbConfig.sysAppUserTableName();
        String godId = store.stringResult("select Id from " + table + " where UserName = 'tester'", null);
        store.execSql("update " + table + " set UserLevelId = 4 where UserName = 'regular'");
        try {
            desktopRegistry(access, UserLevel.Admin);
            operation(access, "App.ConnectionInfo", Map.of(), true);
            operation(access, "App.ResourceTranslations.Load", Map.of(), true);
            var profile = operation(access, "App.GetStringResources", Map.of(), true);
            assertEquals("Admin", profile.get("UserLevel"));
            assertEquals(true, profile.get("CanEditTranslations"));
            var denied = operation(access, "AppUser.ResetPassword",
                    Map.of("UserId", godId, "NewPassword", UUID.randomUUID().toString()), false);
            assertEquals("Only a God user can reset a God account's password.", denied.get("ErrorText"));
        } finally {
            store.execSql("update " + table + " set UserLevelId = 2 where UserName = 'regular'");
        }
    }
    /** Exercises password whitespace, transaction rollback and session revocation over HTTPS. */
    private void operations(String god, SqlStore store) throws Exception {
        String core = UUID.randomUUID().toString();
        String password = SPACES + core + SPACES;
        var create = Map.of("UserName", "regular", "FullName", "Regular User", "Password", password);
        operation(god, "AppUser.Create", create, true);
        var duplicate = operation(god, "AppUser.Create", create, false);
        assertEquals("The password operation failed.", duplicate.get("ErrorText"));
        String regular = signIn("regular", password);
        String other = signIn("regular", password);
        operation(regular, "AppUser.Create", create, false);
        diagnostics(god, regular);
        settings(god, regular);
        translations(god, regular, store);
        var view = DataRegistry.selectViews().get("PurchasesByMonth");
        var previousLevel = view.securityLevel();
        try {
            view.setSecurityLevel(UserLevel.Admin);
            desktopRegistry(god, UserLevel.God);
            administrator(regular, store);
            desktopRegistry(regular, UserLevel.User);
            readModels(god, regular, store);
            new DocumentRequests(this, regular, store).verify();
        } finally {
            view.setSecurityLevel(previousLevel);
        }

        String id = store.stringResult("select Id from " + DbConfig.sysAppUserTableName() + " where UserName = 'regular'", null);
        String replacement = SPACES + UUID.randomUUID() + SPACES;
        var change = Map.of("CurrentPassword", password, "NewPassword", replacement);
        var reset = Map.of("UserId", id, "NewPassword", UUID.randomUUID().toString());
        operation(regular, "AppUser.ResetPassword", reset, false);
        operation(god, "AppUser.ResetPassword", Map.of("UserId", id, "NewPassword", SPACES), false);
        operation(regular, "AppUser.ChangePassword", Map.of("CurrentPassword", password, "NewPassword", SPACES), false);
        operation(regular, "AppUser.ChangePassword", Map.of("CurrentPassword", core, "NewPassword", replacement), false);
        store.execSql("create trigger failRevoke before update of RevokedAt on AppUserSession begin select raise(abort,'failed'); end");
        operation(god, "AppUser.ResetPassword", reset, false);
        var failure = operation(regular, "AppUser.ChangePassword", change, false);
        assertEquals("The password operation failed.", failure.get("ErrorText"));
        store.execSql("drop trigger failRevoke");
        authorized("startup", null, 200, other);
        operation(regular, "AppUser.ChangePassword", change, true);
        authorized("startup", null, 200, regular);
        authorized("startup", null, 401, other);
        String next = signIn("regular", replacement);
        operation(god, "AppUser.ResetPassword", reset, true);
        authorized("startup", null, 401, regular);
        authorized("startup", null, 401, next);
        signIn("regular", reset.get("NewPassword"));
        authorized("startup", null, 200, god);
    }
    /** Runs all eight API routes on a real TLS socket with hostname verification enabled. */
    @Test
    void https() throws Exception {
        Path path = folder.resolve("test.p12");
        var context = tls(path);
        SysConfig.setAppFolderPath(folder);
        try (var server = host(path).run("--minierp.load-sample-data=true");
             var http = HttpClient.newBuilder().sslContext(context).connectTimeout(Duration.ofSeconds(5)).build()) {
            client = http;
            String port = server.getEnvironment().getRequiredProperty("local.server.port");
            base = URI.create("https://127.0.0.1:" + port + "/api/");
            String password = UUID.randomUUID().toString();
            var tokens = install(password);
            login(password);
            var database = server.getBean(AppDb.class);
            var tasks = server.getBean(ScheduledTaskHolder.class).getScheduledTasks();
            assertEquals(1, tasks.size());
            var scheduled = tasks.iterator().next();
            var task = assertInstanceOf(FixedRateTask.class, scheduled.getTask());
            assertEquals(Duration.ofHours(1), task.getInitialDelayDuration());
            assertEquals(Duration.ofHours(1), task.getIntervalDuration());
            assertNotNull(scheduled.nextExecution());
            var store = new SqlStore(database.getReadyConnection());
            String count = "select count(*) from AppUserSession";
            assertEquals(2, store.integerResult(count, -1));
            task.getRunnable().run();
            assertEquals(1, store.integerResult(count, -1));
            String access = tokens.accessToken();
            boolean previous = Db.settings().logSqlStatements();
            try {
                Db.settings().setLogSqlStatements(false);
                operations(access, store);
            } finally {
                Db.settings().setLogSqlStatements(previous);
            }
            String refresh = Json.serialize(Map.of("RefreshToken", tokens.refreshToken()));
            var rotated = Json.deserialize(send("refresh", refresh, 200), TokenResponse.class);
            authorized("startup", null, 200, rotated.accessToken());
            send("refresh", refresh, 401);
            authorized("startup", null, 401, rotated.accessToken());
        } finally {
            SysConfig.setAppFolderPath(null);
        }
    }
}
