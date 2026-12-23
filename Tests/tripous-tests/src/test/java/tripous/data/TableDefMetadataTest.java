/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.data;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.sql.SQLException;
import java.util.Collections;
import java.util.EnumSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/** Verifies optional table completion independently of module initialization. */
class TableDefMetadataTest {
    private final SqlStore store = new SqlStore(new DbConnectionInfo());
    private final Set<FieldDef> inferred = Collections.newSetFromMap(new IdentityHashMap<>());

    //  ● Test data
    /** Creates a physical column in the order reported by the database. */
    private static DbMetaColumn column(String name, String type, int position) {
        var col = new DbMetaColumn();
        col.setName(name);
        col.setDataType(type);
        col.setOrdinalPosition(position);
        return col;
    }
    /** Builds a table description without sorting the supplied columns. */
    private static DbMetaTable metadata(DbMetaColumn... columns) {
        var source = new DbMetaTable();
        source.setName("Country");
        source.columns().addAll(List.of(columns));
        return source;
    }

    //  ● Module configuration
    /** SELECT metadata works independently of the opt-in module setting. */
    @Test
    void defaultsToExplicitDefinitions() throws SQLException {
        boolean previous = DbConfig.allowUpdatingTableSchema();
        var info = new DbConnectionInfo();
        info.setConnectionString("Database=:memory:");
        var local = new SqlStore(info);
        try {
            assertFalse(previous);
            for (boolean enabled : new boolean[]{true, false}) {
                DbConfig.setAllowUpdatingTableSchema(enabled);
                assertEquals(enabled, DbConfig.allowUpdatingTableSchema());
                assertEquals("CountryName", local.getSelectSqlSchema("select 'Greece' as CountryName").getFirst().name());
            }
        } finally {
            DbConfig.setAllowUpdatingTableSchema(previous);
        }
    }

    //  ● Metadata completion
    /** Retains application order and appends only missing columns in physical order. */
    @Test
    void appendsMissingFieldsOnce() {
        var table = new TableDef();
        var active = table.addBoolean("Active");
        var local = table.addString("LocalOnly", 32);
        var colName = column("Name", "TEXT", 2);
        var colId = column("Id", "INTEGER", 1);
        var colActive = column("ACTIVE", "INTEGER", 3);
        colActive.setIsNullable(true);
        var source = metadata(colActive, colName, colId);
        table.updateFrom(source, store, inferred);
        assertEquals(List.of(colActive, colName, colId), source.columns());
        assertEquals(List.of("Active", "LocalOnly", "Id", "Name"), table.fields().stream().map(FieldDef::name).toList());
        assertSame(active, table.getField("ACTIVE"));
        assertTrue(active.isBoolean());
        assertEquals(DataFieldType.Boolean, active.dataType());
        assertSame(local, table.getField("LocalOnly"));
        var id = table.getField("Id");
        assertEquals(DataFieldType.Int64, id.dataType());
        assertSame(table, id.tableDef());
        assertEquals(2, inferred.size());
        assertTrue(inferred.contains(id));
        assertTrue(inferred.contains(table.getField("Name")));
        assertFalse(inferred.contains(active));
        var sameName = new TableDef().addInt64("Id");
        assertFalse(inferred.contains(sameName));
        inferred.clear();
        table.updateFrom(source, store, inferred);
        assertTrue(inferred.isEmpty());
        assertSame(id, table.getField("Id"));
        assertEquals(4, table.fields().size());
    }
    /** Physical length and nullability refresh independently of the explicit logical type and flags. */
    @Test
    void refreshesNativeAttributes() {
        var table = new TableDef();
        var name = table.addString("Name", 100, "Details", "Country name");
        name.setLookupSource("Countries").setLocator("CountrySearch").setDefaultValue("Unknown")
                .addFlags(FieldFlags.Hidden, FieldFlags.Required);
        var snapshot = table.addString("OriginalName", 48).setSnapshotOf("Country.Name");
        var colName = column("NAME", "", 1);
        colName.setSizeInChars(24);
        var colSnapshot = column("OriginalName", "TEXT", 2);
        var source = metadata(colName, colSnapshot);
        table.updateFrom(source, store, inferred);
        assertTrue(inferred.isEmpty());
        assertFalse(name.isNullable());
        assertEquals(24, name.maxLength());
        assertEquals("Details", name.group());
        assertEquals("Country name", name.titleKey());
        assertEquals("Countries", name.lookupSource());
        assertEquals("CountrySearch", name.locator());
        assertEquals("Unknown", name.defaultValue());
        assertEquals("Country.Name", snapshot.snapshotOf());
        assertEquals(48, snapshot.maxLength());
        colName.setIsNullable(true);
        colName.setSizeInChars(0);
        table.updateFrom(source, store, inferred);
        assertTrue(name.isNullable());
        assertEquals(24, name.maxLength());
        assertEquals(EnumSet.of(FieldFlags.Hidden, FieldFlags.Required), name.flags());
    }
    /** Matching physical columns cannot overwrite extra or locally computed fields. */
    @Test
    void leavesNonNativeFieldsAlone() {
        var table = new TableDef();
        var extra = table.addString("Hint", 60).addFlags(FieldFlags.Extra);
        var calculated = table.addString("Label", 80).setExpression("Name");
        var source = metadata(column("Hint", "TEXT", 1), column("Label", "TEXT", 2));
        for (var col : source.columns()) {
            col.setIsComputed(true);
            col.setSizeInChars(10);
        }
        table.updateFrom(source, store, inferred);
        assertTrue(inferred.isEmpty());
        assertTrue(extra.isNullable());
        assertTrue(calculated.isNullable());
        assertEquals(60, extra.maxLength());
        assertEquals(80, calculated.maxLength());
        assertEquals("Name", calculated.expression());
        assertEquals(EnumSet.of(FieldFlags.Extra), extra.flags());
        assertTrue(calculated.flags().isEmpty());
    }
    /** Database-generated values remain readable and are omitted even from generator-mode inserts. */
    @Test
    void excludesGeneratedColumnsFromWrites() {
        var table = new TableDef();
        table.setName("Country");
        var id = table.addIntegerId();
        var originalFlags = id.flags();
        var colId = column("Id", "INTEGER", 1);
        colId.setIsIdentity(true);
        var colLabel = column("Label", "TEXT", 3);
        colLabel.setIsComputed(true);
        table.updateFrom(metadata(colId, column("Name", "TEXT", 2), colLabel), store, inferred);
        assertEquals(DataFieldType.Integer, id.dataType());
        assertTrue(id.flags().containsAll(originalFlags));
        assertTrue(id.isNoInsertOrUpdate());
        assertTrue(table.getField("Label").isNoInsertOrUpdate());
        var sql = table.buildSql(OidMode.Generator);
        assertEquals("select Id, Name, Label from Country", sql.selectSql());
        assertEquals("insert into Country (Name) values (:Name)", sql.insertRowSql());
        assertEquals("update Country set Name = :Name where Id = :Id", sql.updateRowSql());
    }
    /** A later unsupported declaration leaves completed fields and their identities available. */
    @Test
    void keepsEarlierUpdatesOnFailure() {
        var table = new TableDef();
        var name = table.addString("Name", 100);
        var colName = column("Name", "TEXT", 2);
        colName.setSizeInChars(16);
        var source = metadata(column("Later", "TEXT", 4), column("Unknown", "", 3),
                colName, column("Id", "TEXT", 1));
        assertThrows(UnsupportedOperationException.class, () -> table.updateFrom(source, store, inferred));
        assertEquals(16, name.maxLength());
        assertEquals(1, inferred.size());
        assertTrue(inferred.contains(table.getField("Id")));
        assertNull(table.findField("Unknown"));
        assertNull(table.findField("Later"));
        table.addInteger("Unknown");
        table.updateFrom(source, store, inferred);
        assertTrue(inferred.contains(table.getField("Later")));
        assertEquals(2, inferred.size());
    }

    //  ● Relation fields
    /** A blank master field defaults to Id even when the master uses another primary key. */
    @Test
    void resolvesRelationDefaults() {
        var master = new TableDef();
        master.setName("Country");
        master.addStringId("Code");
        var detail = master.addDetail("City", " ", null);
        var key = detail.addIntegerId("CityKey");
        assertEquals("", detail.detailField());
        assertThrows(IllegalStateException.class, () -> master.getRelationFields(detail));
        assertThrows(IllegalStateException.class, detail::checkDescriptor);
        detail.setDetailField("CityKey");
        var relation = master.getRelationFields(detail);
        assertNull(relation.master());
        assertSame(key, relation.detail());
        assertThrows(IllegalStateException.class, master::checkDescriptor);
        var id = master.addInteger("Id");
        detail.setDetailField(" ");
        assertThrows(IllegalStateException.class, master::checkDescriptor);
        assertThrows(IllegalStateException.class, () -> master.getRelationFields(detail));
        detail.setDetailField("CityKey");
        assertSame(id, master.getRelationFields(detail).master());
        assertSame(key, master.getRelationFields(detail).detail());
        master.checkDescriptor();
    }
    /** Name resolution is case-insensitive and does not reconcile incompatible declarations. */
    @Test
    void resolvesExplicitFieldsWithoutChangingWidths() {
        var master = new TableDef();
        master.setName("Country");
        var key = master.addIntegerId("CountryKey");
        var detail = master.addDetail("City", "COUNTRYKEY", "countryid");
        detail.addStringId();
        assertNull(master.getRelationFields(detail).detail());
        detail.updateFrom(metadata(column("CountryId", "INTEGER", 1)), store, inferred);
        var relation = master.getRelationFields(detail);
        assertSame(key, relation.master());
        assertSame(detail.getField("CountryId"), relation.detail());
        assertTrue(inferred.contains(relation.detail()));
        assertEquals(DataFieldType.Int64, relation.detail().dataType());
        assertThrows(IllegalStateException.class, master::checkDescriptor);
        relation.detail().setDataType(DataFieldType.Integer);
        master.checkDescriptor();
    }

    //  ● SQLite integration
    /** Completes an empty definition and runs its generated writes against a stored computed column. */
    @Test
    void completesTableFromSqlite(@TempDir Path folder) throws SQLException {
        var info = new DbConnectionInfo();
        info.setConnectionString("Database=" + folder.resolve("country.db"));
        var local = new SqlStore(info);
        local.execSql("create table Country (Id text primary key, Name varchar(24) not null, Active integer, "
                + "Label text generated always as (upper(Name)) stored)");
        var source = DbSchemaLoader.load(info).tables().stream()
                .filter(item -> item.name().equalsIgnoreCase("Country")).findFirst().orElseThrow();
        var table = new TableDef();
        table.setName("Country");
        table.updateFrom(source, local, inferred);
        assertEquals(4, inferred.size());
        assertFalse(table.getField("Name").isNullable());
        assertEquals(DataFieldType.Int64, table.getField("Active").dataType());
        assertTrue(table.getField("Label").isNoInsertOrUpdate());
        try (var tbl = table.createDescriptorTable()) {
            assertEquals(24, tbl.findColumn("Name").maxLength());
        }
        var sql = table.buildSql(OidMode.None);
        var insert = new SqlParams().add("Id", "1").add("Name", "Greece").add("Active", 1);
        assertEquals(1, local.execSql(sql.insertRowSql(), insert));
        var update = new SqlParams().add("Id", "1").add("Name", "Italy").add("Active", 0);
        assertEquals(1, local.execSql(sql.updateRowSql(), update));
        try (var tbl = local.select(sql.selectSql())) {
            assertEquals("ITALY", tbl.rows().getFirst().get("Label"));
        }
    }
}
