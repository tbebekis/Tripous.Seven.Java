/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.tests;

import org.junit.jupiter.api.Test;
import tripous.AppUser;
import tripous.Json;
import tripous.UserContext;
import tripous.UserLevel;
import tripous.data.ConfigPropertyDef;
import tripous.data.ConfigScope;
import tripous.data.ConfigValueKind;
import tripous.data.DataRegistry;

import java.util.Arrays;
import java.util.EnumSet;

import static org.junit.jupiter.api.Assertions.*;

/** Verifies configuration metadata, permissions and C# JSON conventions. */
class ConfigPropertyDefTest {
    //  ● Fixtures
    /** Builds a context with exactly the supplied levels. */
    private static UserContext context(UserLevel first, UserLevel... other) {
        return new UserContext(AppUser.builder().userLevel(EnumSet.of(first, other)).build());
    }

    //  ● Metadata
    /** Preserves the C# IDs, including the non-contiguous long text kinds. */
    @Test
    void preservesIds() {
        assertEquals(0, ConfigScope.System.value());
        assertEquals(1, ConfigScope.Company.value());
        assertEquals(2, ConfigScope.User.value());
        assertArrayEquals(new int[] {0, 1, 2, 3, 4, 5, 6, 7, 8, 50, 100},
                Arrays.stream(ConfigValueKind.values()).mapToInt(ConfigValueKind::value).toArray());
    }
    /** Requires an explicit name, a value kind and nonempty scopes. */
    @Test
    void validatesDefinitions() {
        var def = new ConfigPropertyDef();
        assertThrows(IllegalStateException.class, def::checkDescriptor);
        def.setName("Ui.Theme");
        def.checkDescriptor();
        assertEquals(ConfigValueKind.String, def.kind());
        assertEquals(EnumSet.allOf(ConfigScope.class), def.scopes());
        var scopes = EnumSet.of(ConfigScope.User);
        def.setScopes(scopes);
        scopes.clear();
        def.scopes().clear();
        assertTrue(def.supportsScope(ConfigScope.User));
        assertFalse(def.supportsScope(ConfigScope.Company));
        assertFalse(def.supportsScope(null));
        def.setKind(null);
        assertThrows(IllegalStateException.class, def::checkDescriptor);
        def.setKind(ConfigValueKind.Integer).setScopes(scopes);
        assertThrows(IllegalStateException.class, def::checkDescriptor);
    }

    //  ● Access
    /** Checks inherited and independent flags without changing the user or definition. */
    @Test
    void enforcesAllRequiredLevels() {
        var def = new ConfigPropertyDef();
        var admin = context(UserLevel.Admin);
        var user = context(UserLevel.User);
        assertTrue(def.canAccess(null));
        def.setSecurityLevel(EnumSet.of(UserLevel.None));
        assertTrue(def.canAccess(new UserContext(null)));
        def.setSecurityLevel(EnumSet.of(UserLevel.Guest));
        assertFalse(def.canAccess(null));
        assertFalse(def.canAccess(new UserContext(null)));
        assertTrue(def.canAccess(user));
        assertTrue(def.canAccess(admin));
        assertFalse(def.canAccess(context(UserLevel.Service)));
        def.setSecurityLevel(EnumSet.of(UserLevel.User));
        assertFalse(def.canAccess(context(UserLevel.Guest)));
        assertTrue(def.canAccess(admin));
        assertEquals(EnumSet.of(UserLevel.Admin), admin.currentUser().userLevel());
        var required = EnumSet.of(UserLevel.Admin, UserLevel.ClientApp);
        def.setSecurityLevel(required);
        required.clear();
        def.securityLevel().clear();
        assertFalse(def.canAccess(admin));
        assertFalse(def.canAccess(user));
        assertTrue(def.canAccess(context(UserLevel.Admin, UserLevel.ClientApp)));
        assertTrue(def.canAccess(context(UserLevel.God)));
    }

    //  ● JSON
    /** Reads and writes named C# flags while excluding runtime callbacks. */
    @Test
    void roundTripsMetadata() {
        var def = Json.deserialize("""
                {"Name":"Ui.Layout","Kind":"Object","SecurityLevel":"Admin, Service",
                 "Scopes":"System, User","TypeName":"GridLayout","EditorClassName":"LayoutEditor",
                 "DefaultValue":"{}","GroupName":"Ui"}
                """, ConfigPropertyDef.class);
        def.checkDescriptor();
        assertEquals(EnumSet.of(UserLevel.Admin, UserLevel.Service), def.securityLevel());
        assertEquals(EnumSet.of(ConfigScope.System, ConfigScope.User), def.scopes());
        def.setApplyValueFunc((property, value) -> fail("Metadata changes must not apply values."));
        String json = Json.serialize(def);
        assertTrue(json.contains("\"Admin, Service\""));
        assertTrue(json.contains("\"System, User\""));
        assertFalse(json.contains("ApplyValueFunc"));
        var copy = (ConfigPropertyDef) def.clone();
        assertNull(copy.applyValueFunc());
        assertEquals(ConfigValueKind.Object, copy.kind());
        assertEquals("GridLayout", copy.typeName());
        assertEquals("LayoutEditor", copy.editorClassName());
        assertEquals("{}", copy.defaultValue());
        assertEquals("Ui", copy.groupName());
        assertEquals(def.securityLevel(), copy.securityLevel());
        assertEquals(def.scopes(), copy.scopes());
        def.clear();
        assertNotNull(def.applyValueFunc());
        assertEquals("All", def.jsonScopes());
        assertEquals("None", def.jsonSecurityLevel());
        assertThrows(IllegalArgumentException.class, () -> def.setJsonSecurityLevel("Admin, Unknown"));
        assertThrows(IllegalArgumentException.class, () -> def.setJsonScopes("Invalid"));
    }

    //  ● Registration
    /** Registers once, preserves spelling and leaves unrelated registrations intact. */
    @Test
    void registersProperties() {
        var properties = DataRegistry.configProperties();
        assertThrows(IllegalArgumentException.class, () -> DataRegistry.addConfigProperty(" "));
        var def = DataRegistry.addConfigProperty("Test.Ui.Theme");
        try {
            assertSame(def, properties.get("test.ui.theme"));
            assertEquals("Test.Ui.Theme", def.name());
            assertThrows(IllegalStateException.class, () -> DataRegistry.addConfigProperty("TEST.UI.Theme"));
            assertSame(def, DataRegistry.configProperties().findOrAdd("Test.UI.Theme"));
        } finally {
            properties.remove(def);
        }
    }
}
