/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.data;

import java.util.ArrayList;
import java.util.List;

/** Carries the registered locators referenced by a table. */
public class JsonLocatorList {
    private List<JsonLocatorDef> items = new ArrayList<>();

    //  ● Construction
    /** Creates an empty packet for JSON input. */
    public JsonLocatorList() {
    }
    /** Builds a separate plan for each distinct locator and reference field pair. */
    public JsonLocatorList(TableDef source) {
        if (source == null) {
            return;
        }
        var mapper = new LocatorMapper();
        for (var field : source.fields()) {
            if (field.locator() == null || field.locator().isBlank()) {
                continue;
            }
            var locator = DataRegistry.locators().find(field.locator());
            if (locator != null && items.stream().noneMatch(item -> item.name().equalsIgnoreCase(locator.name())
                    && field.name().equalsIgnoreCase(item.mapPlan().referenceField()))) {
                items.add(new JsonLocatorDef(locator, mapper.createPlan(locator, source, field)));
            }
        }
    }

    //  ● Properties
    /** Returns the items. */
    public List<JsonLocatorDef> items() {
        return items;
    }
    /** Sets the items. */
    public void setItems(List<JsonLocatorDef> value) {
        items = value;
    }
}
