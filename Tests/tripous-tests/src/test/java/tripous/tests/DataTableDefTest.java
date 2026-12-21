/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.tests;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tripous.BaseDef;
import tripous.Json;
import tripous.data.DataFieldDef;
import tripous.data.DataFieldType;
import tripous.data.DataTableDef;
import tripous.data.DbConfig;
import tripous.data.DbConnectionInfo;
import tripous.data.SqlStore;
import tripous.data.UniqueConstraintDef;

import java.nio.file.Path;
import java.sql.SQLException;
import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** Tests portable table definitions and their execution through SqlStore. */
class DataTableDefTest {
    //  ● Private methods
    /** Creates an empty named table. */
    private static DataTableDef customer() {
        var table = new DataTableDef();
        table.setName("Customer");
        return table;
    }

    //  ● Definitions
    /** Verifies C# SQL order, optional names and whitespace normalization. */
    @Test
    void rendersConstraintsInDeclarationGroups() {
        var table = customer();
        table.addId();
        var code = table.addString("Code", 32, true, "'new'").setUnique();
        table.addString("ParentId", 40).setForeignKey(" Parent . Id ");
        var constraint = table.addUniqueConstraint(" Code, ,ParentId, ");
        assertEquals("""
                CREATE TABLE Customer (
                    Id @NVARCHAR(40) @NOT_NULL PRIMARY KEY,
                    Code @NVARCHAR(32) DEFAULT 'new' @NOT_NULL,
                    ParentId @NVARCHAR(40) @NULL,
                    CONSTRAINT UQ_Customer_Code UNIQUE (Code),
                    CONSTRAINT UQ_Customer_Code_ParentId UNIQUE (Code, ParentId),
                    CONSTRAINT FK_Customer_ParentId FOREIGN KEY (ParentId) REFERENCES Parent (Id)
                )""", table.getDefText());
        assertEquals("", constraint.name());
        assertThrows(IllegalArgumentException.class, constraint::getDefText);
        constraint.setName("UQ_Pair");
        assertEquals("CONSTRAINT UQ_Pair UNIQUE (Code, ParentId)", constraint.getDefText());
        code.setForeignKey("Region.Code", "FK_Custom");
        assertTrue(table.getDefText().contains("CONSTRAINT FK_Custom FOREIGN KEY (Code) REFERENCES Region (Code)"));
    }
    /** Field helpers retain defaults and return the actual fields. */
    @Test
    void addsTypedFields() {
        var table = customer();
        assertSame(table.addId("KeyId", 36), table.fields().getFirst());
        assertEquals(36, table.fields().getFirst().length());
        assertEquals(96, table.addString("Title").length());
        assertEquals("Rank integer DEFAULT 0 @NULL", table.addInteger("Rank", false, "0").getDefText());
        table.addInt64("Total");
        table.addFloat("Rate");
        assertEquals("18, 4", table.addDecimal("Balance").decimalPart());
        assertEquals("12, 2", table.addDecimal("Amount", "12, 2").decimalPart());
        table.addDateTime("Created");
        table.addDate("Birth");
        table.addBoolean("Active");
        table.addBlob("Photo");
        table.addTextBlob("Notes", true);
        table.addField("Value", DataFieldType.Decimal);
        assertEquals(List.of(DataFieldType.String, DataFieldType.String, DataFieldType.Integer,
                DataFieldType.Int64, DataFieldType.Double, DataFieldType.Decimal_, DataFieldType.Decimal_,
                DataFieldType.DateTime, DataFieldType.Date, DataFieldType.Boolean, DataFieldType.Blob,
                DataFieldType.TextBlob, DataFieldType.Decimal), table.fields().stream().map(DataFieldDef::dataType).toList());
        table.checkDescriptor();
    }
    /** Lookup keys capture the chosen default while a normal Id keeps following DbConfig. */
    @Test
    void createsLookupWithFixedKeyType() {
        var previous = DbConfig.defaultPrimaryKeyType();
        try {
            DbConfig.setDefaultPrimaryKeyType(DataFieldType.Integer);
            var lookup = DataTableDef.createLookup("City", true, true);
            var id = customer().addId();
            DbConfig.setDefaultPrimaryKeyType(DataFieldType.Int64);
            assertEquals(DataFieldType.Int64, id.dataType());
            assertEquals("""
                    CREATE TABLE City (
                        Id integer @NOT_NULL PRIMARY KEY,
                        Code @NVARCHAR(40) @NOT_NULL,
                        Name @NVARCHAR(96) @NOT_NULL,
                        IsActive @BOOL DEFAULT 1 @NOT_NULL,
                        CONSTRAINT UQ_City_Code UNIQUE (Code),
                        CONSTRAINT UQ_City_Name UNIQUE (Name)
                    )""", lookup.getDefText());
            assertEquals(2, DataTableDef.createLookup("City").fields().size());
            assertEquals(DataFieldType.String, DataTableDef.createLookup("City", false, false,
                    DataFieldType.String).fields().getFirst().dataType());
            assertThrows(IllegalArgumentException.class,
                    () -> DataTableDef.createLookup("City", false, false, DataFieldType.Decimal));
        } finally {
            DbConfig.setDefaultPrimaryKeyType(previous);
        }
    }

    //  ● Validation
    /** Checks field names, primary keys and case-insensitive field lookup. */
    @Test
    void rejectsInvalidTables() {
        assertThrows(IllegalArgumentException.class, new DataTableDef()::getDefText);
        assertThrows(IllegalArgumentException.class, () -> DataTableDef.createLookup("Bad Name"));
        var table = customer();
        assertThrows(IllegalStateException.class, table::checkDescriptor);
        table.addId();
        var field = table.addInteger("ID");
        assertThrows(IllegalStateException.class, table::getDefText);
        field.setName("Other");
        field.setIsPrimaryKey(true);
        assertThrows(IllegalStateException.class, table::getDefText);
        field.setIsPrimaryKey(false);
        var constraint = table.addUniqueConstraint("other, Missing");
        assertThrows(IllegalStateException.class, table::getDefText);
        constraint.setFieldNames("other, ID");
        table.checkDescriptor();
    }
    /** Field, table and foreign key constraints share one name space. */
    @Test
    void checksConstraintNamesAndFields() {
        var constraint = new UniqueConstraintDef();
        assertThrows(IllegalStateException.class, constraint::checkDescriptor);
        constraint.setFieldNames(" , , ");
        assertThrows(IllegalStateException.class, constraint::checkDescriptor);
        constraint.setFieldNames("Bad Name");
        assertThrows(IllegalArgumentException.class, constraint::checkDescriptor);
        var table = customer();
        var field = table.addInteger("Code").setUnique();
        var unique = table.addUniqueConstraint("Code", "uq_customer_CODE");
        assertThrows(IllegalStateException.class, table::getDefText);
        unique.setName("Invalid name");
        assertThrows(IllegalArgumentException.class, table::getDefText);
        unique.setName("FK_Customer_Code");
        field.setForeignKey("Parent.Id");
        assertThrows(IllegalStateException.class, table::checkDescriptor);
    }
    /** Checks deterministic uppercase SHA-256 suffixes, the minimum limit and explicit names. */
    @Test
    void limitsOnlyGeneratedNames() {
        int previous = DbConfig.generatedIdentifierMaxLength();
        try {
            var table = customer();
            var code = table.addString("Code").setUnique();
            table.addString("Όνομα").setUnique();
            DbConfig.setGeneratedIdentifierMaxLength(63);
            assertTrue(table.getDefText().contains("UQ_Customer_______0E393092E730 UNIQUE"));
            DbConfig.setGeneratedIdentifierMaxLength(14);
            for (int i = 0; i < 2; i++) {
                String sql = table.getDefText();
                assertTrue(sql.contains("U_B0E6A8EA3B10 UNIQUE (Code)"));
                assertTrue(sql.contains("U_0E393092E730 UNIQUE (Όνομα)"));
                Collections.reverse(table.fields());
            }
            String explicit = "UQ_" + "X".repeat(70);
            code.setUniqueConstraintName(explicit);
            assertTrue(table.getDefText().contains("CONSTRAINT " + explicit + " UNIQUE"));
            DbConfig.setGeneratedIdentifierMaxLength(13);
            assertThrows(IllegalStateException.class, table::getDefText);
        } finally {
            DbConfig.setGeneratedIdentifierMaxLength(previous);
        }
    }

    //  ● Copying and JSON
    /** Assignment clones both lists' elements and clear retains the target lists. */
    @Test
    void copiesDescriptorsIndependently() {
        var source = customer();
        source.setTitleKey("Customers");
        source.addId();
        source.addString("Code");
        source.addUniqueConstraint("Code");
        var copy = (DataTableDef) source.clone();
        assertEquals("Customers", copy.titleKey());
        assertEquals(source.getDefText(), copy.getDefText());
        assertNull(copy.fields().getFirst().jsonDataType());
        assertNotSame(source.fields().getFirst(), copy.fields().getFirst());
        assertNotSame(source.uniqueConstraints().getFirst(), copy.uniqueConstraints().getFirst());
        copy.fields().getLast().setName("Other");
        copy.uniqueConstraints().getFirst().setFieldNames("Other");
        assertEquals("Code", source.fields().getLast().name());
        assertEquals("Code", source.uniqueConstraints().getFirst().fieldNames());
        var fields = copy.fields();
        var constraints = copy.uniqueConstraints();
        copy.assign(copy);
        assertThrows(IllegalArgumentException.class, () -> copy.assign(new BaseDef()));
        assertThrows(NullPointerException.class, () -> copy.assign(null));
        copy.clear();
        assertSame(fields, copy.fields());
        assertSame(constraints, copy.uniqueConstraints());
        assertTrue(fields.isEmpty());
        assertTrue(constraints.isEmpty());
        assertEquals("", copy.name());
        source.checkDescriptor();
    }
    /** Both JSON paths restore typed children and replace existing list contents. */
    @Test
    void loadsMutableCollections() {
        var table = customer();
        table.addId();
        table.addInteger("Rank");
        table.addUniqueConstraint("Rank");
        String text = Json.serialize(table);
        var loaded = Json.deserialize(text, DataTableDef.class);
        assertEquals(table.getDefText(), loaded.getDefText());
        assertNull(loaded.fields().getFirst().jsonDataType());
        var target = DataTableDef.createLookup("Old");
        target.addUniqueConstraint("Name");
        var fields = target.fields();
        var constraints = target.uniqueConstraints();
        Json.populateObject(target, text);
        assertSame(fields, target.fields());
        assertSame(constraints, target.uniqueConstraints());
        assertEquals(table.getDefText(), target.getDefText());
    }

    //  ● SQLite
    /** Executes portable DDL and checks defaults, composite uniqueness and generated 64-bit keys. */
    @Test
    void createsUsableTable(@TempDir Path folder) throws SQLException {
        var info = new DbConnectionInfo();
        info.setConnectionString("Database=" + folder.resolve("definitions.db"));
        var store = new SqlStore(info);
        var table = customer();
        table.addInt64("Id").setIsPrimaryKey(true);
        table.addString("Code", 40, true);
        table.addInt64("Amount", true);
        table.addBoolean("Active", true, "1");
        table.addUniqueConstraint("Code, Amount");
        store.createTable(table.getDefText());
        store.execSql("INSERT INTO Customer (Id, Code, Amount) VALUES (2147483648, 'A', 1)");
        store.execSql("INSERT INTO Customer (Code, Amount) VALUES ('A', 2147483648)");
        assertEquals(2147483649L, store.selectResult("SELECT MAX(Id) FROM Customer"));
        assertEquals(2147483648L, store.selectResult("SELECT MAX(Amount) FROM Customer"));
        assertEquals(1, ((Number) store.selectResult("SELECT MIN(Active) FROM Customer")).intValue());
        var error = assertThrows(SQLException.class,
                () -> store.execSql("INSERT INTO Customer (Code, Amount) VALUES ('A', 1)"));
        assertTrue(error.getMessage().contains("UNIQUE constraint failed"));
    }
}
