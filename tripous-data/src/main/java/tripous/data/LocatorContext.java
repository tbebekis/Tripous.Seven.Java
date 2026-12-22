/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.data;

import java.util.Map;
import java.util.TreeMap;

/** Carries the locator name and application values for one execution. */
public class LocatorContext {
    private String locatorName;
    private final Map<String, Object> params = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);

    //  ● Construction
    /** Creates an unnamed context. */
    public LocatorContext() {
    }
    /** Creates a context for a registered locator. */
    public LocatorContext(String locatorName) {
        this.locatorName = locatorName;
    }

    //  ● Properties
    /** Returns the registered locator name. */
    public String locatorName() {
        return locatorName;
    }
    /** Sets the registered locator name. */
    public void setLocatorName(String value) {
        locatorName = value;
    }
    /** Returns live case-insensitive parameters. ConnectionName selects the store. */
    public Map<String, Object> params() {
        return params;
    }
}
