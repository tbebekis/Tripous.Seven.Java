/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package minierp.lib;

import java.util.ArrayList;
import java.util.List;

import tripous.TypeStore;
import tripous.data.DataRegistry;
import tripous.data.LookupItem;
import tripous.data.LookupSource;

/** Lists registered document modules for document type configuration. */
public final class DocumentModuleLookupSource extends LookupSource {
    //  ● Construction
    /** Creates a registry-backed source without opening a connection. */
    public DocumentModuleLookupSource() {
    }

    //  ● Lookup items
    /** Returns the current document module names in case-insensitive order. */
    @Override
    public List<LookupItem> getList() {
        var items = new ArrayList<LookupItem>();
        for (var module : DataRegistry.modules()) {
            var type = TypeStore.find(module.className());
            if (type != null && DocumentDataModule.class.isAssignableFrom(type)) {
                items.add(new LookupItem(module.name(), module.name()));
            }
        }
        items.sort((left, right) -> String.CASE_INSENSITIVE_ORDER.compare(left.displayText(), right.displayText()));
        return items;
    }
}
