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

/** Rendered WebDesk form and the metadata exposed to the browser. */
public class WebFormProviderPacket {
    private String name;
    private String titleKey;
    private String title;
    private String module;
    private String viewName;
    private String itemViewName;
    private String group;
    private boolean isReadOnly;
    private boolean isCustom;
    private String jsFormClassType;
    private String jsDataModuleClassType;
    private String html;
    private final List<WebFormSelectPacket> selectList = new ArrayList<>();
    private final List<String> cssFiles = new ArrayList<>();
    private final List<String> javaScriptFiles = new ArrayList<>();

    //  ● Construction
    /** Creates an empty packet for JSON input or provider output. */
    public WebFormProviderPacket() {
    }

    //  ● Properties
    /** Returns the name. */
    public String name() {
        return name;
    }
    /** Sets the name. */
    public WebFormProviderPacket setName(String value) {
        name = value;
        return this;
    }
    /** Returns the localization key. */
    public String titleKey() {
        return titleKey;
    }
    /** Sets the localization key. */
    public WebFormProviderPacket setTitleKey(String value) {
        titleKey = value;
        return this;
    }
    /** Returns the localized title. */
    public String title() {
        return title;
    }
    /** Sets the localized title. */
    public WebFormProviderPacket setTitle(String value) {
        title = value;
        return this;
    }
    /** Returns the module name. */
    public String module() {
        return module;
    }
    /** Sets the module name. */
    public WebFormProviderPacket setModule(String value) {
        module = value;
        return this;
    }
    /** Returns the form view name. */
    public String viewName() {
        return viewName;
    }
    /** Sets the form view name. */
    public WebFormProviderPacket setViewName(String value) {
        viewName = value;
        return this;
    }
    /** Returns the item view name. */
    public String itemViewName() {
        return itemViewName;
    }
    /** Sets the item view name. */
    public WebFormProviderPacket setItemViewName(String value) {
        itemViewName = value;
        return this;
    }
    /** Returns the navigation group. */
    public String group() {
        return group;
    }
    /** Sets the navigation group. */
    public WebFormProviderPacket setGroup(String value) {
        group = value;
        return this;
    }
    /** Returns the read-only flag. */
    @JsonProperty("IsReadOnly")
    public boolean isReadOnly() {
        return isReadOnly;
    }
    /** Sets the read-only flag. */
    @JsonProperty("IsReadOnly")
    public WebFormProviderPacket setReadOnly(boolean value) {
        isReadOnly = value;
        return this;
    }
    /** Returns the custom form flag. */
    @JsonProperty("IsCustom")
    public boolean isCustom() {
        return isCustom;
    }
    /** Sets the custom form flag. */
    @JsonProperty("IsCustom")
    public WebFormProviderPacket setCustom(boolean value) {
        isCustom = value;
        return this;
    }
    /** Returns the browser form class name. */
    public String jsFormClassType() {
        return jsFormClassType;
    }
    /** Sets the browser form class name. */
    public WebFormProviderPacket setJsFormClassType(String value) {
        jsFormClassType = value;
        return this;
    }
    /** Returns the browser module class name. */
    public String jsDataModuleClassType() {
        return jsDataModuleClassType;
    }
    /** Sets the browser module class name. */
    public WebFormProviderPacket setJsDataModuleClassType(String value) {
        jsDataModuleClassType = value;
        return this;
    }
    /** Returns the rendered HTML. */
    public String html() {
        return html;
    }
    /** Sets the rendered HTML. */
    public WebFormProviderPacket setHtml(String value) {
        html = value;
        return this;
    }
    /** Returns the available list queries. */
    @JsonProperty
    public List<WebFormSelectPacket> selectList() {
        return selectList;
    }
    /** Returns the ordered stylesheets. */
    @JsonProperty
    public List<String> cssFiles() {
        return cssFiles;
    }
    /** Returns the ordered scripts. */
    @JsonProperty
    public List<String> javaScriptFiles() {
        return javaScriptFiles;
    }
}
