/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.webdesk;

import tripous.JsonProperty;

import java.util.ArrayList;
import java.util.List;

/** One list query and its browser filters. */
public class WebFormSelectPacket {
    private String name;
    private String titleKey;
    private String title;
    private boolean useFilters;
    private final List<WebFormSelectFilterPacket> filters = new ArrayList<>();

    //  ● Construction
    /** Creates an empty packet for JSON input or provider output. */
    public WebFormSelectPacket() {
    }

    //  ● Properties
    /** Returns the name. */
    public String name() {
        return name;
    }
    /** Sets the name. */
    public WebFormSelectPacket setName(String value) {
        name = value;
        return this;
    }
    /** Returns the localization key. */
    public String titleKey() {
        return titleKey;
    }
    /** Sets the localization key. */
    public WebFormSelectPacket setTitleKey(String value) {
        titleKey = value;
        return this;
    }
    /** Returns the localized title. */
    public String title() {
        return title;
    }
    /** Sets the localized title. */
    public WebFormSelectPacket setTitle(String value) {
        title = value;
        return this;
    }
    /** Returns the filter flag. */
    public boolean useFilters() {
        return useFilters;
    }
    /** Sets the filter flag. */
    public WebFormSelectPacket setUseFilters(boolean value) {
        useFilters = value;
        return this;
    }
    /** Returns the ordered filters. */
    @JsonProperty
    public List<WebFormSelectFilterPacket> filters() {
        return filters;
    }
}
