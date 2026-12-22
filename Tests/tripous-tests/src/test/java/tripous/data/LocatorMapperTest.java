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

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** Exercises locator plans and assignments independently of the search engine. */
public class LocatorMapperTest {
    private final LocatorMapper mapper = new LocatorMapper();

    //  ● Plan construction
    /** Projects the selected product into a working order line using its actual column names. */
    @Test
    void mapsProductIntoOrderLine() {
        var line = new TableDef();
        line.setName("OrderLine");
        line.addInt64Id();
        var reference = line.addInt64("ProductId");
        line.addString("Name");
        line.addString("ProductName").setSnapshotOf("p.NAME");
        line.addString("LocalNote").setAlias("Note");
        var product = line.addJoin("ProductId", "Product", "P");
        product.addString("Name");
        product.addString("Code");
        product.addString("Unit").setAlias("ProductUnit");
        var locator = new LocatorDef();
        locator.setName("Products");
        locator.setKeyField("ProductKey");
        locator.addResultFields("name", "PRODUCTKEY", "Code", "productunit", "Note", "Unknown");
        var plan = mapper.createPlan(locator, line, reference);
        assertEquals("Products", plan.locatorName());
        assertEquals("ProductId", plan.referenceField());
        assertEquals(List.of("ProductKey", "name", "Code", "productunit", "Note"),
                plan.items().stream().map(LocatorMapItem::sourceField).toList());
        assertEquals(List.of("ProductId", "ProductName", "P__Code", "ProductUnit", "LocalNote"),
                plan.items().stream().map(LocatorMapItem::targetField).toList());
        var tblProducts = new DataTable();
        tblProducts.addColumn(new DataColumn<>("ProductKey", Long.class));
        for (String name : List.of("Name", "Code", "ProductUnit", "Note")) {
            tblProducts.addColumn(new DataColumn<>(name, String.class));
        }
        var source = tblProducts.addRow(5000000000L, "Coffee", "COF-01", "kg", "Fresh");
        try (var tblLine = line.createWorkingTable()) {
            var target = tblLine.newRow();
            target.set("Id", 1L);
            target.set("Name", "Local");
            tblLine.addRow(target);
            tblLine.acceptChanges();
            mapper.apply(plan, source, target);
            assertEquals(5000000000L, target.get("ProductId"));
            assertEquals("Coffee", target.get("ProductName"));
            assertEquals("Local", target.get("Name"));
            assertEquals("COF-01", target.get("P__Code"));
            assertEquals("kg", target.get("ProductUnit"));
            assertEquals("Fresh", target.get("LocalNote"));
            assertEquals(DataRowState.Modified, target.state());
            assertEquals(DataRowState.Added, source.state());
            tblLine.rejectChanges();
            assertNull(target.get("ProductId"));
            assertNull(target.get("ProductName"));
        }
    }
    /** The first source wins and only the reference field's direct join participates. */
    @Test
    void ignoresDuplicateTargetsAndUnrelatedJoins() {
        var table = new TableDef();
        var reference = table.addInt64("CountryId");
        table.addString("Label").setAlias("Text");
        var country = table.addJoin("countryid", "Country", "C");
        country.addString("Name").setAlias("CountryName");
        country.addJoin("RegionId", "Region").addString("RegionCode");
        table.addJoin("OtherId", "Country", "Other").addString("Extra");
        var locator = new LocatorDef();
        locator.addResultFields("ID", "CountryId", "Text", "Label", "Name", "CountryName", "RegionCode", "Extra");
        var plan = mapper.createPlan(locator, table, reference);
        assertEquals(List.of("Id", "Text", "Name"), plan.items().stream().map(LocatorMapItem::sourceField).toList());
        assertEquals(List.of("CountryId", "Label", "CountryName"),
                plan.items().stream().map(LocatorMapItem::targetField).toList());
    }
    /** A partial declaration yields an empty plan retaining the available names. */
    @Test
    void allowsMissingDefinitions() {
        var table = new TableDef();
        var reference = table.addInt64("CityId");
        var locator = new LocatorDef();
        locator.setName("Cities");
        var plan = mapper.createPlan(locator, null, reference);
        assertEquals("Cities", plan.locatorName());
        assertEquals("CityId", plan.referenceField());
        assertTrue(plan.items().isEmpty());
        assertTrue(mapper.createPlan(null, table, reference).items().isEmpty());
        assertTrue(mapper.createPlan(locator, table, null).items().isEmpty());
    }
    /** Keeps explicitly added mappings in order across JSON serialization. */
    @Test
    void preservesManualMappings() {
        var plan = new LocatorMapPlan();
        plan.setLocatorName("Products");
        plan.setReferenceField("ProductId");
        assertSame(plan.add("Id", "ProductId"), plan.items().getFirst());
        plan.add("Name", "ProductName");
        var copy = Json.deserialize(Json.serialize(plan), LocatorMapPlan.class);
        assertEquals("Products", copy.locatorName());
        assertEquals("ProductId", copy.referenceField());
        assertEquals(2, copy.items().size());
        assertEquals("Id", copy.items().getFirst().sourceField());
        assertEquals("ProductName", copy.items().getLast().targetField());
    }

    //  ● Assignment
    /** An absent result column leaves its target intact, while clearing a selection writes null. */
    @Test
    void distinguishesMissingColumnsFromNullValues() {
        var plan = new LocatorMapPlan();
        plan.add("Missing", "Retained");
        plan.add("Value", "Optional");
        plan.add("Value", "Required");
        plan.add("Value", "Locked");
        plan.add("Value", "Absent");
        var tblSource = new DataTable();
        tblSource.addColumn(new DataColumn<>("Value", String.class));
        var source = tblSource.addRow("New");
        var tblTarget = new DataTable();
        for (String name : List.of("Retained", "Optional", "Required", "Locked")) {
            tblTarget.addColumn(new DataColumn<>(name, String.class));
        }
        var target = tblTarget.addRow("Old", "Old", "Old", "Old");
        tblTarget.findColumn("Required").setAllowDbNull(false);
        tblTarget.findColumn("Locked").setReadOnly(true);
        mapper.apply(plan, source, target);
        assertEquals("Old", target.get("Retained"));
        assertEquals("New", target.get("Optional"));
        assertEquals("New", target.get("Required"));
        assertEquals("Old", target.get("Locked"));
        source.set("Value", null);
        mapper.apply(plan, source, target);
        assertNull(target.get("Optional"));
        assertEquals("New", target.get("Required"));
        assertEquals("Old", target.get("Retained"));
        mapper.apply(plan, null, target);
        assertNull(target.get("Retained"));
        assertEquals("Old", target.get("Locked"));
        assertEquals("New", target.get("Required"));
        mapper.apply(null, source, target);
        mapper.apply(plan, source, null);
    }
    /** Uses ordinary row setters and retains preceding assignments if a later write fails. */
    @Test
    void propagatesColumnErrorsInAssignmentOrder() {
        var plan = new LocatorMapPlan();
        plan.add("Name", "First");
        plan.add("Name", "Short");
        var tblSource = new DataTable();
        tblSource.addColumn(new DataColumn<>("Name", String.class));
        var tblTarget = new DataTable();
        tblTarget.addColumn(new DataColumn<>("First", String.class));
        tblTarget.addColumn(new DataColumn<>("Short", String.class, "Short", null, 2));
        var target = tblTarget.addRow("A", "B");
        var source = tblSource.addRow("Coffee");
        assertThrows(IllegalArgumentException.class, () -> mapper.apply(plan, source, target));
        assertEquals("Coffee", target.get("First"));
        assertEquals("B", target.get("Short"));
    }
}
