/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.tests;

import org.junit.jupiter.api.Test;
import tripous.CollectionChangeAction;
import tripous.CommandDef;
import tripous.CommandDisplayMode;
import tripous.CommandPlace;
import tripous.Json;
import tripous.JsonProperty;
import tripous.UserLevel;
import tripous.data.ConfigPropertyDef;
import tripous.data.ConfigScope;
import tripous.data.DataColumnType;
import tripous.data.DataFieldType;
import tripous.data.DataMode;
import tripous.data.DataRowState;
import tripous.data.FieldDef;
import tripous.data.FieldFlags;
import tripous.data.IsolationLevel;
import tripous.data.JsonLocatorDef;
import tripous.data.LocatorActions;
import tripous.data.LocatorDef;
import tripous.data.ModuleDef;
import tripous.data.OidMode;
import tripous.data.SelectDef;
import tripous.data.SelectViewDef;

import java.util.EnumSet;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/** Verifies C# enum input while preserving Java's existing output contracts. */
public class JsonEnumInputTest {
    /** Uses sparse codes for both keys and values. */
    public static class Sample {
        @JsonProperty
        public Map<DataMode, DataFieldType> modes;
    }

    //  ● Ordinary enums
    /** Accepts explicit codes and names regardless of declaration order. */
    @Test
    void explicitValues() {
        for (String token : List.of("4", "\"4\"", "\"edit\"", "\"Edit\"")) {
            assertEquals(DataMode.Edit, Json.deserialize(token, DataMode.class));
        }
        assertEquals(IsolationLevel.Unspecified, Json.deserialize("\"-1\"", IsolationLevel.class));
        assertEquals(IsolationLevel.ReadCommitted, Json.deserialize("4096", IsolationLevel.class));
        assertEquals(OidMode.AutoInc, Json.deserialize("2", OidMode.class));
        assertEquals("\"Edit\"", Json.serialize(DataMode.Edit));
        assertArrayEquals(new DataFieldType[]{DataFieldType.Date, DataFieldType.Int64},
                Json.deserialize("[32, \"1024\"]", DataFieldType[].class));
    }
    /** Numeric object keys also use stable codes. */
    @Test
    void numericKeys() {
        var sample = Json.deserialize("{\"Modes\":{\"2\":1024,\"4\":\"32\"}}", Sample.class);
        assertEquals(Map.of(DataMode.Insert, DataFieldType.Int64, DataMode.Edit, DataFieldType.Date), sample.modes);
        assertThrows(RuntimeException.class, () -> Json.deserialize("{\"Modes\":{\"1\":1}}", Sample.class));
    }
    /** An ordinal, combination, fraction or overflowing integer must never select a different constant. */
    @Test
    void rejectsUndeclaredValues() {
        for (String token : List.of("1", "\"1\"", "6", "2.0", "2e0", "\"2.0\"", "4294967298", "\"4294967298\"")) {
            assertThrows(RuntimeException.class, () -> Json.deserialize(token, DataMode.class), token);
        }
        assertThrows(RuntimeException.class, () -> Json.deserialize("0", CollectionChangeAction.class));
        assertThrows(RuntimeException.class, () -> Json.deserialize("\"0\"", CollectionChangeAction.class));
        assertEquals(CollectionChangeAction.Add, Json.deserialize("\"Add\"", CollectionChangeAction.class));
    }
    /** Marked row states retain their strict JSON integer contract. */
    @Test
    void markedEnumsRemainNumeric() {
        assertEquals("16", Json.serialize(DataRowState.Modified));
        assertEquals(DataRowState.Modified, Json.deserialize("16", DataRowState.class));
        for (String token : List.of("\"Modified\"", "\"16\"", "17", "16.0")) {
            assertThrows(RuntimeException.class, () -> Json.deserialize(token, DataRowState.class));
        }
    }

    //  ● Flag properties
    /** Numeric and quoted values work for new definitions, nested commands and existing roots. */
    @Test
    void commandFlags() {
        String text = """
                {"Name":"Sales","DisplayMode":"1","PlaceIn":5,"SecurityLevel":"4",
                 "Children":[{"Name":"New","PlaceIn":"2","SecurityLevel":256}]}
                """;
        var existing = new CommandDef();
        Json.populateObject(existing, text);
        for (var def : List.of(existing, Json.deserialize(text, CommandDef.class))) {
            assertEquals(CommandDisplayMode.Dialog, def.displayMode());
            assertEquals(EnumSet.of(CommandPlace.Menu, CommandPlace.TreeView), def.placeIn());
            assertEquals(UserLevel.Admin, def.securityLevel());
            var child = def.children().get("New");
            assertEquals(UserLevel.Service, child.securityLevel());
            assertEquals(EnumSet.of(CommandPlace.ToolBar), child.placeIn());
            var output = Json.deserialize(Json.serialize(def), Map.class);
            assertEquals("Menu, TreeView", output.get("PlaceIn"));
            assertEquals("Admin", output.get("SecurityLevel"));
            assertEquals("Dialog", output.get("DisplayMode"));
        }
    }
    /** Unknown bits, mixed formats, fractions and overflow cannot silently change access. */
    @Test
    void invalidMasks() {
        for (String token : List.of("6", "260", "4100", "\"Admin, Service\"", "\"None, Admin\"",
                "16", "\"16\"", "-1", "4.0", "\"User, 4\"", "4294967300")) {
            String text = "{\"SecurityLevel\":" + token + "}";
            assertThrows(RuntimeException.class, () -> Json.deserialize(text, CommandDef.class), token);
            assertThrows(RuntimeException.class, () -> Json.deserialize(text, ModuleDef.class), token);
            assertThrows(RuntimeException.class, () -> Json.deserialize(text, SelectViewDef.class), token);
            assertThrows(RuntimeException.class, () -> Json.deserialize(text, ConfigPropertyDef.class), token);
        }
        assertThrows(RuntimeException.class, () -> Json.deserialize("{\"PlaceIn\":8}", CommandDef.class));
        assertThrows(RuntimeException.class, () -> Json.deserialize("{\"Flags\":8192}", FieldDef.class));
        assertThrows(RuntimeException.class, () -> Json.deserialize("{\"Scopes\":8}", ConfigPropertyDef.class));
        assertThrows(RuntimeException.class, () -> Json.deserialize("{\"AllowedActions\":16}", LocatorDef.class));
        assertThrows(RuntimeException.class, () -> Json.deserialize("{\"ColumnTypes\":{\"X\":1024}}", SelectDef.class));
    }
    /** Scope bits use ConfigScopeFlags rather than the stored ConfigScope IDs. */
    @Test
    void scopeAndAccessMasks() {
        var config = Json.deserialize("{\"Scopes\":5,\"SecurityLevel\":4}", ConfigPropertyDef.class);
        assertEquals(EnumSet.of(ConfigScope.System, ConfigScope.User), config.scopes());
        var required = UserLevel.Admin;
        assertEquals(required, config.securityLevel());
        assertEquals(required, Json.deserialize("{\"SecurityLevel\":\"4\"}", ModuleDef.class).securityLevel());
        assertEquals(required, Json.deserialize("{\"SecurityLevel\":4}", SelectViewDef.class).securityLevel());
        assertEquals("All", Json.deserialize("{\"Scopes\":\"7\"}", ConfigPropertyDef.class).jsonScopes());
        assertEquals("None", Json.deserialize("{\"Scopes\":0}", ConfigPropertyDef.class).jsonScopes());
    }
    /** Reads composite field, locator and SELECT column masks. */
    @Test
    void dataMasks() {
        var field = Json.deserialize("{\"Flags\":\"33\"}", FieldDef.class);
        assertEquals(EnumSet.of(FieldFlags.Hidden, FieldFlags.Boolean), field.flags());
        var actions = EnumSet.of(LocatorActions.ShowList, LocatorActions.Edit);
        assertEquals(actions, Json.deserialize("{\"AllowedActions\":9}", LocatorDef.class).allowedActions());
        assertEquals(actions, Json.deserialize("{\"AllowedActions\":\"9\"}", JsonLocatorDef.class).allowedActions());
        var select = Json.deserialize("{\"ColumnTypes\":{\"City\":513}}", SelectDef.class);
        assertEquals(EnumSet.of(DataColumnType.Text, DataColumnType.Lookup), select.columnTypes().get("City"));
    }
}
