/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.tests;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tripous.AppUser;
import tripous.Json;
import tripous.TypeStore;
import tripous.UserContext;
import tripous.UserLevel;
import tripous.data.*;
import tripous.remoteops.*;

import java.math.BigInteger;
import java.nio.file.Path;
import java.sql.SQLException;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/** Exercises remote references through the dispatcher and a private SQLite database. */
public class RemoteReferenceTest {
    private static final long key = 9007199254740993L;
    private static final UserContext admin = new UserContext(
            AppUser.builder().userLevel(UserLevel.Admin).build());
    private final DbConnectionInfo info = new DbConnectionInfo();
    private final ModuleDef module = new ModuleDef();
    private LookupDef lookup;
    private LocatorDef locator;

    /** Supplies Boolean keys independently of the database provider's integer mapping. */
    public static class RemoteBooleanLookup extends LookupSource {
        //  ● Choices
        /** Includes a missing label to exercise the empty display text fallback. */
        @Override
        public List<LookupItem> getList() {
            return List.of(new LookupItem(false, null), new LookupItem(true, "Yes"));
        }
    }

    //  ● Fixtures
    /** Registers an admin-only reference to two contacts with adjacent 64-bit keys. */
    @BeforeEach
    void prepare(@TempDir Path directory) throws SQLException {
        RemOp.initialize();
        String name = "Contacts" + UUID.randomUUID().toString().replace("-", "");
        info.setName(name);
        info.setConnectionString("Database=" + directory.resolve("contacts.db"));
        Db.connections().add(info);
        var store = new SqlStore(info);
        store.execSql("create table Contacts (Id integer primary key, Name text, Code text)");
        store.execSql("insert into Contacts values (9007199254740992, 'Alice', 'AA'),"
                + " (9007199254740993, 'Alina', 'BB')");
        module.setName(name);
        module.setConnectionName(name);
        module.setSecurityLevel(UserLevel.Admin);
        module.table().setName("Orders");
        module.table().addStringId();
        module.table().addInt64("ContactId").setAlias("Customer").setLookupSource(name).setLocator(name);
        DataRegistry.modules().add(module);
        lookup = DataRegistry.addLookup(name);
        lookup.setConnectionName(name).setTableName("Contacts");
        locator = DataRegistry.addLocator(name);
        locator.setSource("Contacts").setWebForm("ContactForm").setMinimumSearchLength(2);
        locator.add("Id", DataFieldType.Int64);
        locator.add("Name");
        locator.add("Code");
        locator.addSingleRowSearchFields("Name");
        locator.addMultiRowSearchFields("Code");
        locator.addResultFields("Id", "Name", "Code");
    }
    /** Releases only registrations owned by this test. */
    @AfterEach
    void restore() {
        DataRegistry.modules().remove(module);
        DataRegistry.lookups().remove(lookup);
        DataRegistry.locators().remove(locator);
        Db.connections().remove(info.name());
        DbSchemas.remove(info.name());
    }
    /** Uses an alias and supplies an unrelated client context that must be ignored. */
    private RemoteRequest request(String operation) {
        var request = new RemoteRequest();
        request.setId(UUID.randomUUID().toString());
        request.setOperationName(operation);
        request.setParam("ModuleName", module.name());
        request.setParam("ReferenceField", "cUsToMeR");
        request.setParam("Context", Map.of("LocatorName", "Other", "Params", Map.of("ConnectionName", "Other")));
        return request;
    }
    /** Passes the input through the JSON boundary before dispatch. */
    private RemoteResponse send(RemoteRequest request) {
        return RemoteOperations.execute(Json.deserialize(Json.serialize(request), RemoteRequest.class), admin);
    }
    /** Reads the detached table from a successful response. */
    private JsonDataTable table(RemoteResponse response) {
        assertTrue(response.isSuccess(), response.errorText());
        return assertInstanceOf(JsonDataTable.class, response.findResult("Table"));
    }

    //  ● Reference resolution
    /** Checks access before disclosing tables and rejects attempts to supply a source directly. */
    @Test
    void restrictsReferences() {
        for (String operation : List.of("Lookup.GetList", "Locator.GetInfo", "Locator.Execute")) {
            var request = request(operation);
            request.setParam("TableName", "Unrelated");
            var denied = RemoteOperations.execute(request);
            assertFalse(denied.isSuccess());
            assertTrue(denied.errorText().contains("Access denied"));
            assertFalse(send(request).isSuccess());
            request.setParam("TableName", "orders");
            request.setParam("ReferenceField", "Id");
            request.setParam("LocatorName", locator.name());
            request.setParam("LookupSource", lookup.name());
            assertFalse(send(request).isSuccess());
            request.setParam("ReferenceField", " ");
            assertFalse(send(request).isSuccess());
            request.setParam("ModuleName", "Unknown");
            assertFalse(send(request).isSuccess());
        }
    }
    /** A local name takes precedence over an alias and detail references stay in their table. */
    @Test
    void scopesReferenceToSelectedTable() {
        module.table().addString("Customer");
        var detail = module.table().addDetail("Lines", "Id", "OrderId");
        detail.addStringId();
        detail.addString("OrderId");
        detail.addInt64("PersonId").setAlias("Customer").setLocator(locator.name());
        var request = request("Locator.GetInfo");
        assertFalse(send(request).isSuccess());
        request.setParam("TableName", "LINES");
        var response = send(request);
        assertTrue(response.isSuccess(), response.errorText());
        var plan = assertInstanceOf(JsonLocatorMapPlan.class, response.findResult("MapPlan"));
        assertEquals("PersonId", plan.referenceField());
        request.setParam("ReferenceField", "ContactId");
        assertFalse(send(request).isSuccess());
    }

    //  ● Lookups
    /** Retains null choices and the exact declared width in the Id and Name projection. */
    @Test
    void returnsLookupChoices() {
        lookup.setUseNullItem(true);
        var result = table(send(request("Lookup.GetList")));
        assertEquals(lookup.name(), result.name());
        assertEquals(List.of("Id", "Name"), result.columns().stream().map(JsonDataColumn::name).toList());
        assertEquals(DataFieldType.Int64.value(), result.columns().getFirst().dataType());
        assertEquals(3, result.rows().size());
        assertArrayEquals(new Object[]{null, ""}, result.rows().getFirst().data());
        assertTrue(result.rows().stream().allMatch(row -> row.state() == DataRowState.Unchanged.value()));
        var row = result.rows().stream().filter(item -> "Alina".equals(item.data()[1])).findFirst().orElseThrow();
        assertEquals(key, row.data()[0]);
    }
    /** Converts SQLite integers to the field width and rejects overflow. */
    @Test
    void checksLookupWidth() {
        var request = request("Lookup.GetList");
        module.table().getField("ContactId").setDataType(DataFieldType.Integer);
        assertFalse(send(request).isSuccess());
        lookup.setTableName(null).setSqlText("select 1 as Id, 'One' as Name");
        var result = table(send(request));
        assertEquals(1, result.rows().getFirst().data()[0]);
        module.table().getField("ContactId").setDataType(DataFieldType.Boolean);
        assertEquals(DataFieldType.Integer.value(), table(send(request)).columns().getFirst().dataType());
        module.table().getField("ContactId").setDataType(DataFieldType.String);
        lookup.setSqlText("select 'A' as Id, 'Alpha' as Name");
        assertEquals("A", table(send(request)).rows().getFirst().data()[0]);
    }

    /** Returns each stable level once through the remote lookup contract. */
    @Test
    void projectsSingleUserLevels() {
        TypeStore.register(UserLevelLookupSource.class);
        lookup.setClassName(UserLevelLookupSource.class.getName());
        module.table().getField("ContactId").setDataType(DataFieldType.Integer);
        var rows = table(send(request("Lookup.GetList"))).rows();
        assertEquals(7, rows.size());
        for (var level : UserLevel.values()) {
            assertArrayEquals(new Object[]{level.value(), level.name()}, rows.get(level.ordinal()).data());
        }
    }
    /** Projects Boolean values as integers and converts an absent label to empty text. */
    @Test
    void projectsBooleanChoices() {
        TypeStore.register(RemoteBooleanLookup.class);
        lookup.setClassName(RemoteBooleanLookup.class.getName());
        module.table().getField("ContactId").setDataType(DataFieldType.Boolean);
        var rows = table(send(request("Lookup.GetList"))).rows();
        assertArrayEquals(new Object[]{0, ""}, rows.getFirst().data());
        assertArrayEquals(new Object[]{1, "Yes"}, rows.getLast().data());
    }

    //  ● Locators
    /** Reports actions and canonical mapping names separately from locator metadata. */
    @Test
    void returnsMetadataAndPlan() {
        var request = request("Locator.GetInfo");
        var response = send(request);
        assertTrue(response.isSuccess(), response.errorText());
        var metadata = assertInstanceOf(JsonLocatorDef.class, response.findResult("Locator"));
        assertEquals(locator.name(), metadata.name());
        assertEquals(LocatorActions.all(), metadata.allowedActions());
        var plan = assertInstanceOf(JsonLocatorMapPlan.class, response.findResult("MapPlan"));
        assertEquals("ContactId", plan.referenceField());
        assertEquals("Id", plan.items().getFirst().sourceField());
        assertEquals("ContactId", plan.items().getFirst().targetField());
        var actions = EnumSet.of(LocatorActions.ShowList, LocatorActions.View);
        locator.setAllowedActions(actions);
        var packet = send(request).toJsonObject();
        assertEquals(actions, Json.deserialize(Json.serialize(packet.get("Locator")), JsonLocatorDef.class).allowedActions());
    }
    /** Uses only registered scalar inputs for browsing, text and exact keys across JSON. */
    @Test
    void restrictsLocatorResults() {
        locator.setSource("select * from Contacts where Id = :Owner and Code = :Tag");
        locator.addParameter("Owner", DataFieldType.Int64, "ContactId");
        locator.addParameter("Tag", DataFieldType.String, "Code");
        var metadata = send(request("Locator.GetInfo"));
        var packet = (JsonLocatorDef) metadata.findResult("Locator");
        assertEquals("ContactId", packet.parameters().getFirst().sourceField());
        var request = request("Locator.Execute");
        assertEquals("NoResult", send(request).findResult("Status"));
        request.setParam("Parameters", Map.of("Owner", key));
        assertEquals("NoResult", send(request).findResult("Status"));
        request.setParam("Parameters", Map.of("owner", Long.toString(key), "Tag", "BB"));
        assertEquals("SingleResult", send(request).findResult("Status"));
        request.setParam("SearchTerm", "Al");
        assertEquals(key, table(send(request)).rows().getFirst().data()[0]);
        request.setParam("KeyValue", key - 1);
        assertEquals("NoResult", send(request).findResult("Status"));
        request.setParam("KeyValue", key);
        assertEquals("SingleResult", send(request).findResult("Status"));
        for (Object bad : List.of("bad", Map.of("Owner", 1.5), Map.of("Owner", Map.of()),
                Map.of("Owner", true), Map.of("Owner", key, "owner", key),
                Map.of("ConnectionName", "Other"), Map.of("Row", 1), Map.of("Unknown", "BB"))) {
            request.setParam("Parameters", bad);
            assertFalse(send(request).isSuccess(), bad.toString());
        }
    }
    /** Carries an editor snapshot across JSON without exporting local context or live row changes. */
    @Test
    void transfersOnlyInputs() {
        locator.setSource("select * from Contacts where Id = :Owner");
        locator.addParameter("Owner", DataFieldType.Int64, "ContactId");
        var tbl = new DataTable();
        tbl.addColumn(new DataColumn<>("ContactId", Long.class));
        var row = tbl.loadRow(key);
        var search = new LocatorRequest();
        search.setContext(LocatorContext.fromRow(locator, row));
        search.context().params().put("ConnectionName", "PrivateStore");
        row.set("ContactId", key - 1);
        var request = request("Locator.Execute");
        LocatorExecute.setSearchParams(request, search);
        assertEquals(Map.of("Owner", key), request.findParam("Parameters"));
        assertFalse(Json.serialize(request).contains("PrivateStore"));
        assertEquals(key, table(send(request)).rows().getFirst().data()[0]);
        row.set("ContactId", null);
        search.setContext(LocatorContext.fromRow(locator, row));
        LocatorExecute.setSearchParams(request, search);
        assertEquals("NoResult", send(request).findResult("Status"));
    }
    /** Keeps adjacent large keys distinct for numeric and string JSON input. */
    @Test
    void resolvesExactKey() {
        var request = request("Locator.Execute");
        request.setParam("ReferenceField", "contactid");
        for (Object value : List.of(key, Long.toString(key))) {
            request.setParam("KeyValue", value);
            var response = send(request);
            var result = table(response);
            assertEquals("SingleResult", response.findResult("Status"));
            assertEquals(1, response.findResult("Count"));
            assertEquals("ContactForm", response.findResult("WebForm"));
            assertEquals(key, result.rows().getFirst().data()[0]);
            assertEquals("Alina", result.rows().getFirst().data()[1]);
            assertEquals("ContactId", ((JsonLocatorMapPlan) response.findResult("MapPlan")).referenceField());
            assertTrue(Json.serialize(response.toJsonObject()).contains(Long.toString(key)));
        }
        request.setParam("KeyValue", 123);
        assertEquals("NoResult", send(request).findResult("Status"));
    }
    /** Accepts signed ASCII integers and rejects non-ASCII digits before a locator query. */
    @Test
    void checksIntegerKeyDigits() {
        var request = request("Locator.Execute");
        for (var type : List.of(DataFieldType.Integer, DataFieldType.Int64)) {
            locator.fields().get("Id").setDataType(type);
            for (String value : List.of("１２", "1٢", "-३")) {
                request.setParam("KeyValue", value);
                assertFalse(RemoteOperations.execute(request, admin).isSuccess(), value);
                assertFalse(send(request).isSuccess(), value);
            }
            for (String value : List.of(" +12 ", "-12")) {
                request.setParam("KeyValue", value);
                assertEquals("NoResult", send(request).findResult("Status"));
            }
        }
    }
    /** Rejects invalid key shapes and numbers outside the declared range. */
    @Test
    void rejectsInvalidKeys() {
        var request = request("Locator.Execute");
        for (Object value : List.of(true, List.of(1), Map.of("Id", 1), 1.5, "invalid", BigInteger.ONE.shiftLeft(63))) {
            request.setParam("KeyValue", value);
            assertFalse(send(request).isSuccess(), value.toString());
        }
        locator.fields().get("Id").setDataType(DataFieldType.Integer);
        request.setParam("KeyValue", 2147483648L);
        assertFalse(send(request).isSuccess());
    }
    /** Uses the appropriate search fields and keeps locator status independent of dispatch success. */
    @Test
    void searchesAndReportsLimits() {
        var request = request("Locator.Execute");
        request.setParam("SearchTerm", "Ali");
        request.setParam("SearchField", "Name");
        var many = send(request);
        assertTrue(many.isSuccess(), many.errorText());
        assertEquals("MultipleResults", many.findResult("Status"));
        assertEquals(2, many.findResult("Count"));
        locator.setMaximumResultCount(1);
        var limited = send(request);
        assertTrue(limited.isSuccess(), limited.errorText());
        assertEquals("TooManyResults", limited.findResult("Status"));
        assertNotNull(limited.findResult("Message"));
        assertTrue(limited.toJsonObject().containsKey("Table"));
        assertNull(limited.findResult("Table"));
        request.setParam("SearchField", "Code");
        request.setParam("SearchTerm", "BB");
        assertEquals("InvalidRequest", send(request).findResult("Status"));
        for (Object flag : List.of(true, 1, "TRUE")) {
            request.setParam("IsMultiRow", flag);
            assertEquals(key, table(send(request)).rows().getFirst().data()[0]);
        }
    }
}
