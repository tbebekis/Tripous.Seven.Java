/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.data;

import org.junit.jupiter.api.Test;
import tripous.Json;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/** Verifies the locator contract independently of a search engine or UI. */
class LocatorDefTest {
    //  ● Test data
    /** Builds a simple product locator with default search and display fields. */
    private static LocatorDef product() {
        var def = new LocatorDef();
        def.setName("Product");
        def.addFields("Id", "Code", "Name");
        def.addResultFields("Id", "Code", "Name");
        return def;
    }

    //  ● Actions
    /** Checks all masks and named combinations, including the C# composite names. */
    @Test
    void actionCodesAndJson() {
        assertEquals(1, LocatorActions.ShowList.value());
        assertEquals(2, LocatorActions.View.value());
        assertEquals(4, LocatorActions.Add.value());
        assertEquals(8, LocatorActions.Edit.value());
        assertThrows(IllegalArgumentException.class, () -> LocatorActions.fromMask(16));
        assertThrows(IllegalArgumentException.class, () -> LocatorActions.fromMask(-1));
        var def = product();
        assertEquals(LocatorActions.all(), def.allowedActions());
        assertEquals("All", def.jsonAllowedActions());
        for (int mask = 0; mask <= 15; mask++) {
            var actions = LocatorActions.fromMask(mask);
            assertEquals(mask, LocatorActions.toMask(actions));
            def.setAllowedActions(actions);
            String json = Json.serialize(def);
            assertEquals(def.jsonAllowedActions(), Json.deserialize(json, Map.class).get("AllowedActions"));
            assertEquals(actions, Json.deserialize(json, LocatorDef.class).allowedActions());
        }
        def.setAllowedActions(LocatorActions.none());
        assertEquals("None", def.jsonAllowedActions());
        def.setJsonAllowedActions("view, SHOWLIST");
        assertEquals("ShowList, View", def.jsonAllowedActions());
        assertThrows(IllegalArgumentException.class, () -> def.setJsonAllowedActions("Edit, Unknown"));
        assertEquals("ShowList, View", def.jsonAllowedActions());
    }
    /** Changing a supplied or returned set does not modify the descriptor. */
    @Test
    void protectsActionsAndNotifiesChanges() {
        var def = product();
        var changes = new ArrayList<String>();
        def.addPropertyChangedListener(event -> changes.add(event.propertyName()));
        var actions = EnumSet.of(LocatorActions.View);
        def.setAllowedActions(actions).setAllowedActions(actions);
        actions.clear();
        def.allowedActions().clear();
        assertEquals(EnumSet.of(LocatorActions.View), def.allowedActions());
        assertEquals(List.of("allowedActions"), changes);
    }

    //  ● Defaults and validation
    /** Reads current global limits unless the definition supplies positive overrides. */
    @Test
    void resolvesDefaults() {
        var def = product();
        assertEquals("tripous.data.Locator", def.className());
        assertEquals("Product", def.source());
        assertEquals("Id", def.keyField());
        assertEquals("Product", def.form());
        def.setForm("ProductEditor");
        assertEquals("ProductEditor", def.webForm());
        var settings = Db.settings();
        int length = settings.locatorMinimumSearchTextLength();
        int limit = settings.locatorMaximumDropDownRows();
        try {
            settings.setLocatorMinimumSearchTextLength(4);
            settings.setLocatorMaximumDropDownRows(32);
            assertEquals(4, def.minimumSearchLength());
            assertEquals(32, def.maximumResultCount());
            def.setMinimumSearchLength(1).setMaximumResultCount(10);
            assertEquals(1, def.minimumSearchLength());
            assertEquals(10, def.maximumResultCount());
            def.setMinimumSearchLength(-1).setMaximumResultCount(0);
            assertEquals(4, def.minimumSearchLength());
            assertEquals(32, def.maximumResultCount());
        } finally {
            settings.setLocatorMinimumSearchTextLength(length);
            settings.setLocatorMaximumDropDownRows(limit);
        }
    }
    /** Declarations are live, while effective selections are independent copies. */
    @Test
    void resolvesFieldSelections() {
        var def = product();
        def.add("Amount", DataFieldType.Decimal);
        def.add("Notes", DataFieldType.TextBlob);
        def.checkDescriptor();
        assertEquals(List.of("Code", "Name"), def.getSearchFields(false));
        assertEquals(List.of("Code", "Name"), def.getListVisibleFields());
        def.addSingleRowSearchFields("Name", "NAME", " ", null);
        assertEquals(List.of("Name"), def.getSearchFields(true));
        def.addMultiRowSearchFields("Code", "name");
        assertEquals(List.of("Name", "Code"), def.getAllSearchFields());
        assertEquals(List.of("Code", "name"), def.getListVisibleFields());
        def.addListVisibleFields("NAME", "name");
        def.getListVisibleFields().clear();
        def.getResultFields().clear();
        def.getSearchFields(false).clear();
        assertEquals(List.of("NAME"), def.listVisibleFields());
        assertEquals(List.of("Id", "Code", "Name"), def.resultFields());
        assertEquals(List.of("Name"), def.singleRowSearchFields());
        def.checkDescriptor();
    }
    /** An empty search defaults to visible results when only non-string fields are available. */
    @Test
    void fallsBackToResultFields() {
        var def = new LocatorDef();
        def.setName("Numbers");
        def.add("Id", DataFieldType.Int64);
        def.add("Amount", DataFieldType.Decimal);
        def.addResultFields("Amount");
        def.checkDescriptor();
        assertTrue(def.getAllSearchFields().isEmpty());
        assertEquals(List.of("Amount"), def.getListVisibleFields());
    }
    /** Search fields can be absent from results only when not selected for display. */
    @Test
    void validatesEffectiveSelections() {
        assertThrows(IllegalStateException.class, new LocatorDef()::checkDescriptor);
        assertThrows(IllegalStateException.class, product().setKeyField("Unknown")::checkDescriptor);
        var def = product();
        def.resultFields().clear();
        assertThrows(IllegalStateException.class, def::checkDescriptor);
        def.addSearchFields("Code", "Name");
        def.addResultFields("Name");
        assertThrows(IllegalStateException.class, def::checkDescriptor);
        def.addListVisibleFields("Name");
        def.checkDescriptor();
        def.addMultiRowSearchFields("Unknown");
        assertThrows(IllegalStateException.class, def::checkDescriptor);
        def.multiRowSearchFields().clear();
        def.addResultFields("Missing");
        assertThrows(IllegalStateException.class, def::checkDescriptor);
    }
    /** Adding the same name reuses its descriptor and updates its logical type. */
    @Test
    void validatesFields() {
        var def = product();
        var field = def.fields().get("Name");
        assertSame(def, field.locatorDef());
        var changes = new ArrayList<String>();
        field.addPropertyChangedListener(event -> changes.add(event.propertyName()));
        assertSame(field, def.add("NAME", DataFieldType.None));
        assertEquals("Name", field.name());
        assertThrows(IllegalStateException.class, def::checkDescriptor);
        field.setDataType(null);
        assertThrows(IllegalStateException.class, def::checkDescriptor);
        def.add("name");
        def.checkDescriptor();
        assertEquals(List.of("dataType", "dataType", "dataType"), changes);
    }

    //  ● Parameters
    /** Preserves input metadata and keeps client copies independent. */
    @Test
    void declaresTypedInputs() {
        var def = product();
        var parameter = def.addParameter("Company", DataFieldType.String, "Id");
        assertSame(parameter, def.addParameter("company", DataFieldType.Int64, "CompanyId"));
        def.checkDescriptor();
        var copy = Json.deserialize(Json.serialize(def), LocatorDef.class);
        copy.checkDescriptor();
        assertEquals("CompanyId", copy.parameters().get("COMPANY").sourceField());
        var packet = new JsonLocatorDef(def);
        parameter.setSourceField("Other");
        var input = Json.deserialize(Json.serialize(packet), JsonLocatorDef.class).parameters().getFirst();
        assertEquals("Company", input.name());
        assertEquals(DataFieldType.Int64, input.dataType());
        assertEquals("CompanyId", input.sourceField());
        assertEquals(9007199254740993L, input.convert("9007199254740993"));
        assertThrows(IllegalArgumentException.class, () -> input.convert("1.2"));
        assertThrows(IllegalArgumentException.class, () -> input.convert(true));
        assertEquals(1, input.setDataType(DataFieldType.Boolean).convert(true));
        assertEquals(java.time.LocalDate.of(2026, 12, 27), input.setDataType(DataFieldType.Date).convert("2026-12-27"));
        assertThrows(IllegalStateException.class, () -> parameter.setSourceField(" ").checkDescriptor());
        for (String name : List.of("row", "DataRow", "connectionname", "TripousLocatorValue", "a.b")) {
            assertThrows(IllegalArgumentException.class, () -> product()
                    .addParameter(name, DataFieldType.Integer, "Id").checkDescriptor());
        }
    }

    //  ● Copying and JSON
    /** Restores owners and preserves getter-only collections when populating an existing instance. */
    @Test
    void restoresOwners() {
        var def = product().setSource("select Id, Code, Name from Product").setOrderBy("Name");
        def.add("Id", DataFieldType.Int64);
        def.addSearchFields("Code", "Name");
        def.addListVisibleFields("Name");
        String json = Json.serialize(def);
        assertFalse(json.contains("\"LocatorDef\""));
        var copy = Json.deserialize(json, LocatorDef.class);
        copy.checkDescriptor();
        assertSame(copy, copy.fields().get("CODE").locatorDef());
        assertEquals(DataFieldType.Int64, copy.fields().get("Id").dataType());
        assertEquals(json, Json.serialize(copy));
        var fields = copy.fields();
        var visible = copy.listVisibleFields();
        Json.populateObject(copy, Json.serialize(product()));
        assertSame(fields, copy.fields());
        assertSame(visible, copy.listVisibleFields());
        assertTrue(visible.isEmpty());
        assertSame(copy, fields.get("Id").locatorDef());
        var clone = (LocatorDef) product().clone();
        clone.setName("City");
        assertEquals("City", clone.source());
        assertSame(clone, clone.fields().get("Name").locatorDef());
        clone.clear();
        assertTrue(clone.fields().isEmpty());
        clone.setName("Other");
        assertEquals("Other", clone.webForm());
    }
}
