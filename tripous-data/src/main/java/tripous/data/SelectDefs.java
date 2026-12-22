/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.data;

import tripous.DefList;

/** Ordered, named SELECT definitions for a module list or its stock tables. */
public class SelectDefs extends DefList<SelectDef> {
    //  ● Construction
    /** Creates an empty list of SELECT definitions. */
    public SelectDefs() {
        super(SelectDef.class);
    }

    //  ● SELECT registration
    /** Adds a SELECT using its name as the default title key. */
    public SelectDef add(String name, String sqlText) {
        return add(name, sqlText, null);
    }
    /** Adds a named SELECT with optional SQL and title key. */
    public SelectDef add(String name, String sqlText, String titleKey) {
        var select = new SelectDef();
        select.setName(name);
        select.setSqlText(sqlText);
        select.setTitleKey(titleKey);
        add(select);
        return select;
    }
}
