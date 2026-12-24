/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.desktop.fx;

import java.util.LinkedHashMap;
import java.util.Map;

import tripous.data.DataModuleStructureFactBoxData;

/** Combines the ordered item summary and module structure in the built-in Info tab. */
public class ItemStandardInfoFactBoxData {
    private Map<String, Object> itemInfo = new LinkedHashMap<>();
    private DataModuleStructureFactBoxData structure;

    //  ● Construction
    /** Creates an empty summary. */
    public ItemStandardInfoFactBoxData() {
    }

    //  ● Properties
    /** Returns the values in display order. */
    public Map<String, Object> itemInfo() {
        return itemInfo;
    }
    /** Replaces the item values, treating null as an empty summary. */
    public void setItemInfo(Map<String, Object> value) {
        itemInfo = value == null ? new LinkedHashMap<>() : value;
    }
    /** Returns the optional structure of the owning module. */
    public DataModuleStructureFactBoxData structure() {
        return structure;
    }
    /** Sets the structure displayed below the item values. */
    public void setStructure(DataModuleStructureFactBoxData value) {
        structure = value;
    }
}
