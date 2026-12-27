/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package minicrm.webapi;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Path;
import java.security.KeyStore;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import javax.net.ssl.SSLContext;
import javax.net.ssl.TrustManagerFactory;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.SpringApplication;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.scheduling.config.FixedRateTask;
import org.springframework.scheduling.config.ScheduledTaskHolder;
import tripous.CommandDef;
import tripous.Json;
import tripous.SysConfig;
import tripous.data.DataRegistry;
import tripous.data.DbConfig;
import tripous.data.SqlStore;
import tripous.samples.web.TokenResponse;

import static org.junit.jupiter.api.Assertions.*;

/** Exercises a real embedded HTTPS host with an isolated account, certificate and database. */
class ApiEndpointsTest {
    private static final String SPACES = "\u0085\u00A0\u2007\u202F";
    @TempDir Path folder;
    private final String storePassword = UUID.randomUUID().toString();
    private final Path keytool = Path.of(System.getProperty("java.home"), "bin", "keytool");
    private URI base;
    private HttpClient client;

    //  ● Fixture
    /** Generates a temporary server certificate and trusts only its public certificate. */
    private SSLContext tls(Path path) throws Exception {
        var builder = new ProcessBuilder(keytool.toString(), "-genkeypair", "-alias", "server", "-keyalg", "RSA",
                "-keysize", "2048", "-dname", "CN=localhost", "-ext", "SAN=ip:127.0.0.1",
                "-keystore", path.toString(), "-storetype", "PKCS12", "-storepass:env", "TEST_PASSWORD");
        builder.environment().put("TEST_PASSWORD", storePassword);
        assertEquals(0, builder.start().waitFor());
        var server = KeyStore.getInstance(path.toFile(), storePassword.toCharArray());
        var trusted = KeyStore.getInstance("PKCS12");
        trusted.load(null, null);
        trusted.setCertificateEntry("server", server.getCertificate("server"));
        var factory = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
        factory.init(trusted);
        var context = SSLContext.getInstance("TLS");
        context.init(null, factory.getTrustManagers(), null);
        return context;
    }
    /** Excludes deployment settings and binds to an ephemeral loopback port. */
    private SpringApplication host(Path path) {
        var environment = new StandardEnvironment();
        var sources = environment.getPropertySources();
        sources.remove(StandardEnvironment.SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME);
        sources.remove(StandardEnvironment.SYSTEM_PROPERTIES_PROPERTY_SOURCE_NAME);
        sources.addFirst(new MapPropertySource("test", Map.of(
                "spring.config.location", folder.toUri().toString(), "minicrm.load-sample-data", "true",
                "server.address", "127.0.0.1", "server.port", "0", "server.ssl.enabled", "true",
                "server.ssl.key-store", path.toUri().toString(), "server.ssl.key-store-type", "PKCS12",
                "server.ssl.key-store-password", storePassword, "server.forward-headers-strategy", "none")));
        var app = new SpringApplication(AppHost.class);
        app.setEnvironment(environment);
        return app;
    }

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
                "ClientType", "Desktop", "Params", Map.of("ModuleName", "Customer", "IncludeSqlLog", include)));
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
    private Map<?, ?> operation(String access, String name, Map<String, ?> params, boolean success) throws Exception {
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
    /** Confirms object-shaped packets and scope checks using independent users. */
    private void settings(String god, String regular) throws Exception {
        var changes = Map.of("Scope", "User", "Values", Map.of("Ui.Theme", "Forest"));
        operation(regular, "Settings.Save", Map.of("Changes", Json.serialize(changes)), false);
        operation(regular, "Settings.Save", Map.of("Changes", changes), true);
        var invalidTheme = Map.of("Scope", "User", "Values", Map.of("Ui.Theme", "Unknown"));
        assertEquals("Invalid theme.", operation(regular, "Settings.Save",
                Map.of("Changes", invalidTheme), false).get("ErrorText"));
        var invalidChoice = Map.of("Scope", "User", "Values", Map.of("MiniCrm.DefaultActivityTypeId", "99"));
        assertEquals("Invalid choice for 'Default Activity Type'.", operation(regular, "Settings.Save",
                Map.of("Changes", invalidChoice), false).get("ErrorText"));
        var tooLong = Map.of("Scope", "User", "Values", Map.of("Ui.Theme", "x".repeat(513)));
        assertEquals("Invalid value for 'Theme'.", operation(regular, "Settings.Save",
                Map.of("Changes", tooLong), false).get("ErrorText"));
        var packet = (Map<?, ?>) operation(regular, "Settings.Load", Map.of(), true).get("Settings");
        var scopes = (Map<?, ?>) packet.get("Scopes");
        assertFalse(scopes.containsKey("System"));
        assertTrue(((List<?>) scopes.get("User")).stream().anyMatch(item ->
                "Forest".equals(((Map<?, ?>) item).get("Value"))));
        var shared = Map.of("Changes", Map.of("Scope", "System", "Values", Map.of("MiniCrm.DefaultActivityTypeId", "2")));
        operation(regular, "Settings.Save", shared, false);
        operation(god, "Settings.Save", shared, true);
    }
    /** Tests the session language, source protection and resource editing permissions. */
    private void translations(String god, String regular) throws Exception {
        var resources = operation(regular, "App.GetStringResources", Map.of(), true);
        assertEquals("el-GR", resources.get("CultureCode"));
        assertEquals("User", resources.get("UserLevel"));
        assertEquals(false, resources.get("CanEditTranslations"));
        assertEquals("Πελάτες", ((Map<?, ?>) resources.get("StringResources")).get("Customers"));
        assertEquals(true, operation(god, "App.GetStringResources", Map.of(), true).get("CanEditTranslations"));
        String prefix = "App.ResourceTranslations.";
        var edit = Map.of("LanguageId", "CRM-EL", "ResKey", "TestKey", "ResValue", "Κείμενο");
        for (String action : List.of("Load", "Save", "Delete"))
            operation(regular, prefix + action, edit, false);
        var data = operation(god, prefix + "Load", Map.of(), true);
        assertTrue(data.get("Table") instanceof Map);
        var languages = (List<?>) data.get("Languages");
        assertEquals(2, languages.size());
        for (var item : languages) {
            var language = (Map<?, ?>) item;
            assertTrue(language.containsKey("ColumnName"));
            assertEquals("CRM-EN".equals(language.get("LanguageId")), language.get("ReadOnly"));
        }
        for (String id : List.of("CRM-EN", "missing"))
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
    /** Checks role filtering and the shape consumed by a remote desktop session. */
    private void desktopRegistry(String access, boolean administrative) throws Exception {
        var response = operation(access, "App.GetDesktopRegistry", Map.of(), true);
        var registry = (Map<?, ?>) response.get("Registry");
        assertEquals(Set.of("Forms", "Modules", "Lookups", "Locators"), registry.keySet());
        var expected = administrative
                ? List.of("SysLog", "SysAppUsers", "SysLang", "SysNumberSeries", "ActivityType", "Customer", "Contact", "Activity")
                : List.of("ActivityType", "Customer", "Contact", "Activity");
        assertEquals(expected, names(registry.get("Forms")));
        assertEquals(expected, names(registry.get("Modules")));
        for (var item : (List<?>) registry.get("Forms")) {
            var form = (Map<?, ?>) item;
            String name = (String) form.get("Name");
            assertEquals(name, form.get("Module"));
            assertEquals(DataRegistry.modules().get(name).titleKey(), form.get("TitleKey"));
            assertEquals("SysLog".equals(name), form.get("IsReadOnly"));
            assertEquals(switch (name) {
                case "SysLog", "SysAppUsers", "SysLang" -> "System";
                case "SysNumberSeries", "ActivityType" -> "Setup";
                default -> "CRM";
            }, form.get("Group"));
        }
        assertEquals(administrative ? List.of("UserLevel", "AppUserCulture", "ResetPeriod", "ActivityType")
                : List.of("ActivityType"), names(registry.get("Lookups")));
        // The Contact locator first occurs in the Activity detail of Customer.
        assertEquals(List.of("Contact", "Customer"), names(registry.get("Locators")));
        checkExcluded(registry, Set.of("SqlText", "ConnectionName", "ClassName", "ProviderClassName",
                "DesktopControlClassName", "WebViewName", "WebForm", "Source", "OrderBy", "EnumTypeName",
                "Tag", "Expression", "DefaultValue", "Value", "Value2"));
        assertTrue(DataRegistry.locators().get("Contact").source().contains(":CustomerId"));
        var commands = names(response.get("Commands"));
        assertEquals(administrative ? 10 : 7, commands.size());
        assertTrue(commands.contains("ShowAppFolder"));
        for (String name : List.of("LogSql", "ConnectionInfo", "StringResources"))
            assertEquals(administrative, commands.contains(name));
        var definitions = Json.deserialize(Json.serialize(response.get("Commands")), CommandDef[].class);
        assertEquals(commands.size(), definitions.length);
    }
    /** The next call sees an updated role, including the restriction on resetting God. */
    private void administrator(String access, SqlStore store) throws Exception {
        String table = DbConfig.sysAppUserTableName();
        String godId = store.stringResult("select Id from " + table + " where UserName = 'tester'", null);
        store.execSql("update " + table + " set UserLevelId = 4 where UserName = 'regular'");
        try {
            desktopRegistry(access, true);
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
        desktopRegistry(god, true);
        desktopRegistry(regular, false);
        diagnostics(god, regular);
        settings(god, regular);
        translations(god, regular);
        administrator(regular, store);
        desktopRegistry(regular, false);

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
        try (var server = host(path).run();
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
            operations(tokens.accessToken(), store);
        } finally {
            SysConfig.setAppFolderPath(null);
        }
    }
}
