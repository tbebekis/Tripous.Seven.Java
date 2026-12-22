/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.data;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/** Reports the module, main table, typed key and current row state. */
public class ItemInfoFactBoxProvider extends ItemFactBoxProvider {
    //  ● Construction
    /** Creates the built-in item summary provider. */
    public ItemInfoFactBoxProvider() {
    }

    //  ● Item data
    /** Uses empty strings for unavailable values and preserves non-null keys. */
    @Override
    public Map<String, Object> getData(ItemFactBoxContext context) {
        var module = context == null ? null : context.moduleDef();
        var table = context == null ? null : context.tableDef();
        var result = new LinkedHashMap<String, Object>();
        result.put("Module", Objects.toString(module == null ? null : module.name(), ""));
        result.put("Table", Objects.toString(table == null ? null : table.name(), ""));
        result.put("Key", Objects.requireNonNullElse(context == null ? null : context.keyValue(), ""));
        result.put("RowState", Objects.toString(context == null ? null : context.rowState(), ""));
        return result;
    }
}
