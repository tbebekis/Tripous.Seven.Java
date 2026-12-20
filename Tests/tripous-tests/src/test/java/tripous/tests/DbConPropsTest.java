/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.tests;

import org.junit.jupiter.api.Test;
import tripous.data.DbConProp;
import tripous.data.DbConPropDef;
import tripous.data.DbConProps;
import tripous.data.DbConPropType;

import java.util.ArrayList;
import java.util.List;
import java.util.NoSuchElementException;

import static org.junit.jupiter.api.Assertions.*;

/** Tests the public connection property model independently of database drivers. */
class DbConPropsTest {
    //  ● Property types and values
    /** Verifies the numeric mapping against the C# declaration. */
    @Test
    void matchesCSharpPropertyTypes() {
        var types = List.of(DbConPropType.Server, DbConPropType.Port, DbConPropType.Database,
                DbConPropType.UserId, DbConPropType.Password, DbConPropType.IntegratedSecurity,
                DbConPropType.TrustServerCertificate, DbConPropType.SslMode, DbConPropType.Charset,
                DbConPropType.Other);
        for (int index = 0; index < types.size(); index++) {
            assertEquals(index, types.get(index).value());
        }
    }
    /** Displays the original keyword or the logical name without disclosing the value. */
    @Test
    void displaysOnlyTheKey() {
        var prop = new DbConProp();
        assertEquals("", prop.value());
        prop.setPropType(DbConPropType.Password);
        prop.setValue(" α;=β ");
        assertEquals("Password", prop.toString());
        prop.setKeyword("PwD");
        assertEquals("PwD", prop.toString());
        assertEquals(" α;=β ", prop.value());
    }

    //  ● Collection
    /** Missing lookups and updates follow the C# extension methods. */
    @Test
    void missingUpdatesDoNotInsertProperties() {
        var props = new DbConProps();
        var type = DbConPropType.Server;
        assertNull(props.find(type));
        assertFalse(props.hasProp(type));
        assertThrows(NoSuchElementException.class, () -> props.get(type));
        assertThrows(NoSuchElementException.class, () -> props.getValue(type));
        assertThrows(NoSuchElementException.class, () -> props.setValue(type, "db"));
        assertEquals(0, props.size());
    }
    /** Empty and null values differ from significant whitespace. */
    @Test
    void distinguishesEmptyValuesFromWhitespace() {
        var props = new DbConProps();
        var type = DbConPropType.Password;
        props.add(new DbConProp(type, "Pwd", ""));
        assertFalse(props.hasProp(type));
        props.setValue(type, null);
        assertFalse(props.hasProp(type));
        props.setValue(type, " ");
        assertTrue(props.hasProp(type));
        assertEquals(" ", props.getValue(type));
    }
    /** Different driver options keep their spelling and insertion order. */
    @Test
    void retainsMultipleOtherProperties() {
        var props = new DbConProps();
        var first = new DbConProp(DbConPropType.Other, "ApplicationName", "Demo");
        var second = new DbConProp(DbConPropType.Other, "Pooling", "True");
        props.add(first);
        props.add(second);
        assertEquals(2, props.size());
        assertIterableEquals(List.of(first, second), props);
        assertSame(first, props.get(DbConPropType.Other));
        props.setValue(DbConPropType.Other, "Updated");
        assertEquals("ApplicationName", first.keyword());
        assertEquals("Updated", first.value());
        assertEquals("True", second.value());
    }

    //  ● Definitions
    /** Definitions support components without a direct native key. */
    @Test
    void acceptsCompositeComponents() {
        var def = new DbConPropDef(DbConPropType.Port, null);
        assertEquals(DbConPropType.Port, def.propType());
        assertNull(def.nativeKey());
        assertFalse(def.isRequired());
        assertEquals("", def.defaultValue());
        assertTrue(def.aliases().isEmpty());
        assertTrue(def.validValues().isEmpty());
    }
    /** Neither constructor arguments nor returned lists can change a definition. */
    @Test
    void protectsDefinitionLists() {
        var aliases = new ArrayList<>(List.of("SSL Mode"));
        var choices = new ArrayList<>(List.of("Prefer", "Require"));
        var def = new DbConPropDef(DbConPropType.SslMode, "sslmode", "SSL Mode", true,
                "Prefer", aliases, choices);
        aliases.clear();
        choices.clear();
        assertEquals("sslmode", def.nativeKey());
        assertEquals("SSL Mode", def.label());
        assertTrue(def.isRequired());
        assertEquals("Prefer", def.defaultValue());
        assertEquals(List.of("SSL Mode"), def.aliases());
        assertEquals(List.of("Prefer", "Require"), def.validValues());
        assertThrows(UnsupportedOperationException.class, () -> def.aliases().clear());
        assertThrows(UnsupportedOperationException.class, () -> def.validValues().clear());
    }
}
