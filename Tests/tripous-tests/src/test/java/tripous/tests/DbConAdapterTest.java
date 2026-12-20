/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.tests;

import org.junit.jupiter.api.Test;
import tripous.data.DbConAdapter;
import tripous.data.DbConPropDef;
import tripous.data.DbConPropType;
import tripous.data.DbConProps;
import tripous.data.DbServerType;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static tripous.data.DbConPropType.*;

/** Exercises shared input rules without loading a JDBC driver. */
class DbConAdapterTest {
    private final DbConAdapter adapter = new TestAdapter(List.of(
            new DbConPropDef(Server, "Host", "Location", true, "", List.of("Data Source", "DataSource"), List.of()),
            new DbConPropDef(Port, null, "Port", false, "5432", List.of(), List.of()),
            new DbConPropDef(Password, "password", "", false, "", List.of("Pwd"), List.of())));

    /** Supplies a subset of PostgreSQL keywords for parser tests. */
    private static class TestAdapter extends DbConAdapter {
        //  ● Construction
        /** Registers only the supplied definitions. */
        TestAdapter(List<DbConPropDef> definitions) {
            super(definitions);
        }

        //  ● Properties
        /** Identifies the server represented by this fixture. */
        @Override
        public DbServerType serverType() {
            return DbServerType.PostgreSql;
        }

        //  ● JDBC output
        /** This fixture exercises parsing only. */
        @Override
        protected String jdbcUrl(DbConProps props) {
            throw new UnsupportedOperationException();
        }
    }

    //  ● Definitions
    /** Conflicting names fail at registration, even when their case differs. */
    @Test
    void rejectsAmbiguousDefinitions() {
        var error = assertThrows(IllegalArgumentException.class, () -> new TestAdapter(List.of(
                new DbConPropDef(Server, "Host"),
                new DbConPropDef(Database, null, "", false, "", List.of("HOST"), List.of()))));
        for (String part : List.of("TestAdapter", "Server", "Database", "HOST")) {
            assertTrue(error.getMessage().contains(part));
        }
    }
    /** Definitions remain stable when the caller edits the source list. */
    @Test
    void retainsImmutableDefinitions() {
        var defs = new ArrayList<>(adapter.propDefs());
        var copy = new TestAdapter(defs);
        defs.clear();
        assertThrows(UnsupportedOperationException.class, () -> copy.propDefs().clear());
        assertTrue(copy.isValid(Port));
        assertFalse(copy.isValid(Database));
        assertEquals("42", copy.parse("port=42").getValue(Port));
    }
    /** Only locally declared keywords count, independently of labels and editor defaults. */
    @Test
    void usesLocalNamesWithoutApplyingEditorRules() {
        assertEquals(0, adapter.parse(" ; ; ").size());
        var props = adapter.parse("Location=x;TrustServerCertificate=True;Database=db");
        assertEquals(3, props.size());
        for (var prop : props) {
            assertEquals(Other, prop.propType());
        }
        var sqliteKeys = new TestAdapter(List.of(new DbConPropDef(Database, "Data Source")));
        assertEquals("db", sqliteKeys.parse("Data Source=db").getValue(Database));
        assertEquals("db", adapter.parse("Data Source=db").getValue(Server));
    }

    //  ● Parsing
    /** Preserves order, first spelling and exact decoded values across repeated options. */
    @Test
    void preservesQuotedValuesAndAdditionalOptions() {
        var props = adapter.parse("Host=db;Server=\"db\";ApplicationName=One;applicationname='One';"
                + "Password=\" α\"\";=β \";Extra=;OtherKey='it''s'");
        assertEquals(5, props.size());
        var it = props.iterator();
        assertEquals("Host", it.next().keyword());
        assertEquals("ApplicationName", it.next().keyword());
        assertEquals(" α\";=β ", it.next().value());
        assertEquals("", it.next().value());
        assertEquals("it's", it.next().value());
    }
    /** Matches C# whitespace, embedded equals signs and escaped keyword delimiters. */
    @Test
    void handlesWhitespaceAndEscapedKeys() {
        var props = adapter.parse(" ; DataSource\t=\u00a0db\u00a0;A==B=x=y;Pwd= a\tb\nc ; ");
        assertEquals("db", props.getValue(Server));
        assertEquals("A=B", props.get(Other).keyword());
        assertEquals("x=y", props.getValue(Other));
        assertEquals("a\tb\nc", props.getValue(Password));
    }
    /** Invalid syntax fails without exposing input text. */
    @Test
    void rejectsMalformedOptions() {
        for (String input : List.of("=secret", "secret", "secret;Pwd=a", "Pwd='secret",
                "Pwd=\"secret\"junk", "Pwd=secret'", "Pwd=secret\0", "Bad\tKey=secret")) {
            var error = assertThrows(IllegalArgumentException.class, () -> adapter.parse(input));
            assertFalse(error.toString().contains("secret"));
        }
    }

    //  ● Conflicts
    /** Known and additional keys use exact value comparisons in both input orders. */
    @Test
    void rejectsConflictsRegardlessOfOrder() {
        for (String pair : List.of("Host=db;Server=db2", "Password=secret;Password=Secret",
                "Pwd=' secret ';Password=secret", "ApplicationName=secret;applicationname=Secret",
                "Port=0123;Port=123", "Option=true;OPTION=True")) {
            String[] parts = pair.split(";");
            for (String input : List.of(pair, parts[1] + ";" + parts[0])) {
                var error = assertThrows(IllegalArgumentException.class, () -> adapter.parse(input));
                assertFalse(error.toString().contains("secret"));
                assertFalse(error.toString().contains("Secret"));
            }
        }
    }
    /** Composite readers can merge components with separately supplied properties. */
    @Test
    void checksConflictsAfterExpansion() {
        var composite = new TestAdapter(adapter.propDefs()) {
            //  ● Parsing
            /** Expands a test host and port pair. */
            @Override
            protected void readOption(DbConProps props, DbConPropType type, String key, String value) {
                if (type == Server && value.contains(",")) {
                    String[] parts = value.split(",", 2);
                    merge(props, Port, key, parts[1]);
                    value = parts[0];
                }
                super.readOption(props, type, key, value);
            }
        };
        assertEquals(2, composite.parse("Port=1433;Server=db,1433").size());
        for (String input : List.of("Port=1434;Server=db,1433", "Server=db,1433;Port=1434")) {
            assertThrows(IllegalArgumentException.class, () -> composite.parse(input));
        }
    }
}
