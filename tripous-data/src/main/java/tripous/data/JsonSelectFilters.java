/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.data;

import tripous.Json;

import java.util.ArrayList;

/** Ordered query filters represented by a JSON array. */
public class JsonSelectFilters extends ArrayList<JsonSelectFilter> {
    private static final long serialVersionUID = 1L;

    //  ● Construction
    /** Creates an empty filter list. */
    public JsonSelectFilters() {
    }

    //  ● Conversion
    /** Accepts a filter list or a JSON-compatible array of filter objects. */
    public static JsonSelectFilters from(Object value) {
        if (value == null) {
            return new JsonSelectFilters();
        }
        if (value instanceof JsonSelectFilters filters) {
            return filters;
        }
        return Json.deserialize(Json.serialize(value), JsonSelectFilters.class);
    }
}
