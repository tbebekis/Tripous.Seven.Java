/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.data;

import org.junit.jupiter.api.Test;
import tripous.AppUser;
import tripous.Json;
import tripous.UserContext;
import tripous.UserLevel;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.NoSuchElementException;

import static org.junit.jupiter.api.Assertions.*;

/** Checks module policies, descriptor validation and runtime reference restoration. */
class ModuleDefTest {
    //  ● Test data
    /** Builds a simple module without registering it. */
    private static ModuleDef module() {
        var result = new ModuleDef();
        result.setName("Orders");
        result.table().setName("OrderHeader");
        result.table().addStringId();
        return result;
    }
    /** Builds a user with only the supplied levels. */
    private static AppUser user(UserLevel level, UserLevel... other) {
        return AppUser.builder().userLevel(EnumSet.of(level, other)).build();
    }

    //  ● Delete policy
    /** A mandatory version needs a field and survives cloning and JSON transfer. */
    @Test
    void requiresVersionFieldForDelete() {
        var definition = module();
        assertFalse(definition.requireRowVersionOnDelete());
        var changes = new ArrayList<String>();
        definition.addPropertyChangedListener(event -> changes.add(event.propertyName()));
        assertSame(definition, definition.setRequireRowVersionOnDelete(true));
        definition.setRequireRowVersionOnDelete(true);
        assertEquals(List.of("requireRowVersionOnDelete"), changes);
        assertThrows(IllegalStateException.class, definition::checkDescriptor);
        definition.setRowVersionFieldName(" ");
        assertThrows(IllegalStateException.class, definition::checkDescriptor);
        definition.table().addString("Stamp", 36);
        definition.setRowVersionFieldName("Stamp");
        definition.checkDescriptor();
        for (var copy : List.of(definition.clone(), Json.deserialize(Json.serialize(definition), ModuleDef.class))) {
            assertTrue(copy.requireRowVersionOnDelete());
            assertEquals("Stamp", copy.rowVersionFieldName());
        }
    }

    //  ● Defaults
    /** Unassigned settings follow the application defaults until overridden. */
    @Test
    void resolvesDefaults() {
        var definition = new ModuleDef();
        assertTrue(definition.useFilters());
        assertTrue(definition.cascadeDeletes());
        assertFalse(definition.isSingleSelect());
        assertEquals("General", definition.group());
        assertEquals("tripous.data.DataModule", definition.className());
        assertEquals(DbConfig.defaultConnectionName(), definition.connectionName());
        assertEquals("Reporting", definition.setConnectionName("Reporting").connectionName());
        assertEquals(DbConfig.defaultConnectionName(), definition.setConnectionName(" ").connectionName());
        assertNull(definition.codeFieldName());
        assertEquals("Code", definition.setCodeProvider("Sales").codeFieldName());
        assertEquals("Number", definition.setCodeFieldName("Number").setCodeProvider(null).codeFieldName());
        assertEquals(DbConfig.defaultPrimaryKeyType() == DataFieldType.String, definition.guidOids());
        definition.table().addInt64Id();
        assertFalse(definition.guidOids());
        assertTrue(module().guidOids());
    }
    /** Preferred caption names outrank the first string and retain their original spelling. */
    @Test
    void resolvesCaption() {
        var definition = new ModuleDef();
        var table = definition.table();
        assertNull(definition.itemCaptionField());
        table.addString("Title");
        assertEquals("Title", definition.itemCaptionField());
        table.addIntegerId();
        assertEquals("Id", definition.itemCaptionField());
        for (String name : List.of("Description", "Code", "NAME")) {
            table.addString(name);
            assertEquals(name, definition.itemCaptionField());
        }
        assertEquals("Title", definition.setItemCaptionField("Title").itemCaptionField());
    }

    //  ● Validation
    /** Checks the module name, top table, details and both SELECT collections. */
    @Test
    void validatesTreeAndQueries() {
        assertThrows(IllegalStateException.class, new ModuleDef()::checkDescriptor);
        var definition = module();
        definition.checkDescriptor();
        for (var list : List.of(definition.selectList(), definition.stocks())) {
            var select = list.add("Test", "select 1");
            select.setName(" ");
            assertThrows(IllegalStateException.class, definition::checkDescriptor);
            list.clear();
        }
        definition.table().addDetail("Lines", "Id", "OrderId");
        assertThrows(IllegalStateException.class, definition::checkDescriptor);
        definition.setTable(null);
        assertThrows(IllegalStateException.class, definition::checkDescriptor);
        assertTrue(definition.getTables().isEmpty());
    }
    /** Row versions require a writable local string of sufficient capacity. */
    @Test
    void checksRowVersion() {
        var definition = module().setRowVersionFieldName("id");
        assertThrows(IllegalStateException.class, definition::checkDescriptor);
        definition.setRowVersionFieldName("version");
        assertThrows(IllegalStateException.class, definition::checkDescriptor);
        var field = definition.table().addString("Version", 35);
        assertThrows(IllegalStateException.class, definition::checkDescriptor);
        field.setMaxLength(36);
        definition.checkDescriptor();
        field.setMaxLength(-1);
        definition.checkDescriptor();
        field.setFlags(FieldFlags.NoInsertUpdate);
        assertThrows(IllegalStateException.class, definition::checkDescriptor);
        field.setFlags(FieldFlags.Extra);
        assertThrows(IllegalStateException.class, definition::checkDescriptor);
        field.setFlags(FieldFlags.None).setDataType(DataFieldType.Integer);
        assertThrows(IllegalStateException.class, definition::checkDescriptor);
    }
    /** Validates the provider and rejects conflicts with the key or version. */
    @Test
    void checksAutomaticCode() {
        var definition = module().setCodeProvider("OrderNumbers");
        assertThrows(IllegalStateException.class, definition::checkDescriptor);
        var field = definition.table().addString("CODE", 40);
        assertThrows(NoSuchElementException.class, definition::checkDescriptor);
        var provider = DataRegistry.addCodeProvider("orderNumbers");
        try {
            definition.checkDescriptor();
            definition.setRowVersionFieldName("Code");
            assertThrows(IllegalStateException.class, definition::checkDescriptor);
            definition.setRowVersionFieldName(null).setCodeFieldName("Id");
            assertThrows(IllegalStateException.class, definition::checkDescriptor);
            definition.setCodeFieldName(null);
            field.addFlags(FieldFlags.NoInsertUpdate);
            assertThrows(IllegalStateException.class, definition::checkDescriptor);
        } finally {
            DataRegistry.codeProviders().remove(provider);
        }
    }

    //  ● Access
    /** Distinguishes inherited levels from independent application and service flags. */
    @Test
    void checksAllRequiredLevels() {
        var definition = module();
        definition.checkAccess(null);
        definition.setSecurityLevel(UserLevel.Guest);
        assertFalse(definition.canAccess(null));
        assertTrue(definition.canAccess(user(UserLevel.User)));
        assertTrue(definition.canAccess(user(UserLevel.Admin)));
        assertFalse(definition.canAccess(user(UserLevel.Service)));
        var required = EnumSet.of(UserLevel.User, UserLevel.Service, UserLevel.ClientApp);
        definition.setSecurityLevel(required);
        required.clear();
        definition.securityLevel().clear();
        assertThrows(SecurityException.class, () -> definition.checkAccess(null));
        assertFalse(definition.canAccess(user(UserLevel.Admin, UserLevel.Service)));
        definition.checkAccess(new UserContext(user(UserLevel.Admin, UserLevel.Service, UserLevel.ClientApp)));
        assertTrue(definition.canAccess(user(UserLevel.God)));
        assertTrue(definition.setSecurityLevel(UserLevel.None).canAccess(null));
    }
    /** Invalid security names must not silently lower the required access level. */
    @Test
    void rejectsUnknownLevels() {
        var definition = module().setSecurityLevel(UserLevel.Admin);
        assertThrows(IllegalArgumentException.class, () -> definition.setJsonSecurityLevel("User, Unknown"));
        assertEquals(EnumSet.of(UserLevel.Admin), definition.securityLevel());
    }

    //  ● References
    /** Restores all runtime links and excludes joins from the item traversal. */
    @Test
    void reconnectsTree() {
        var definition = module();
        var root = definition.table();
        var lines = root.addDetail("Lines", "Id", "OrderId");
        var parts = lines.addDetail("Parts", "Id", "LineId");
        var notes = root.addDetail("Notes", "Id", "OrderId");
        var join = lines.addJoin("ProductId", "Product");
        assertEquals(List.of(root, lines, parts, notes), definition.getTables());
        assertSame(lines, join.owner());
        assertSame(definition, join.moduleDef());
        assertSame(definition, parts.moduleDef());
        assertSame(lines, parts.master());
        assertSame(definition, parts.addJoin("ColorId", "Color").moduleDef());
        assertSame(definition, notes.addDetail("Tags", "Id", "NoteId").moduleDef());
        parts.details().add(root);
        assertThrows(IllegalStateException.class, definition::getTables);
    }
    /** Copies retain policies and refer only to their own descriptors. */
    @Test
    void reconnectsJsonAndClone() {
        var definition = module().setSingleSelect(true).setCascadeDeletes(false).setUseFilters(false);
        definition.setSecurityLevel(EnumSet.of(UserLevel.Admin, UserLevel.Service));
        definition.detailOrder().put("OrderHeader", List.of("Lines"));
        definition.table().addDetail("Lines", "Id", "OrderId").addIntegerId();
        definition.selectList().add("Open", "select * from OrderHeader").addFilter("Name");
        definition.stocks().add("Products", "select * from Product");
        definition.updateReferences();
        String json = Json.serialize(definition);
        assertTrue(json.contains("Admin, Service"));
        assertFalse(json.contains("\"Owner\""));
        assertFalse(json.contains("\"ModuleDef\""));
        for (var copy : List.of(definition.clone(), Json.deserialize(json, ModuleDef.class))) {
            var table = copy.table();
            assertNotSame(definition.table(), table);
            assertSame(copy, table.moduleDef());
            assertSame(table, table.getField("Id").tableDef());
            assertSame(table, table.details().get("lines").master());
            assertSame(copy, table.details().get("lines").moduleDef());
            assertSame(copy, copy.selectList().get("open").owner());
            assertSame(copy, copy.stocks().get("products").owner());
            assertEquals(1, copy.selectList().getFirst().filterDefs().size());
            assertEquals(List.of("Lines"), copy.detailOrder().get("orderheader"));
            assertEquals(definition.securityLevel(), copy.securityLevel());
            assertTrue(copy.isSingleSelect());
            assertFalse(copy.useFilters());
            assertFalse(copy.cascadeDeletes());
        }
    }
}
