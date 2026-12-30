/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.webdesk;

import tripous.AppUser;
import tripous.BaseDef;
import tripous.CommandDisplayMode;
import tripous.DefList;
import tripous.IDef;
import tripous.JsonProperty;
import tripous.Strings;
import tripous.UserLevel;
import tripous.data.DataRegistry;
import tripous.data.ItemFactBoxDef;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/** Describes a standard data form or a custom WebDesk view. */
public class WebFormDef extends BaseDef {
    public static final String DEFAULT_VIEW_NAME = "WebDataForm";
    public static final String DEFAULT_ITEM_VIEW_NAME = "WebItemPage";

    private CommandDisplayMode defaultDisplayMode = CommandDisplayMode.TabPage;
    private String viewName;
    private String itemViewName;
    private String module;
    private String group;
    private boolean isReadOnly;
    private boolean isCustom;
    private String jsFormClassType;
    private String jsDataModuleClassType;
    private UserLevel securityLevel = UserLevel.None;
    private final List<String> cssFiles = new ArrayList<>();
    private final List<String> javaScriptFiles = new ArrayList<>();
    private final DefList<ItemFactBoxDef> factBoxes = new DefList<>(ItemFactBoxDef.class);

    //  ● Construction
    /** Creates an unrestricted data form with name-based module selection. */
    public WebFormDef() {
    }

    //  ● Descriptor operations
    /** Preserves explicit custom keys and generates plural headings for data forms. */
    @Override
    protected String getTitleKey() {
        String key = super.getTitleKey();
        return isCustom && !isTitleKeyEmpty() ? key : String.join(" ", Strings.splitToWordList(Strings.toPlural(key)));
    }
    /** Checks the module reference and requires a template or provider for a custom form. */
    @Override
    public void checkDescriptor() {
        super.checkDescriptor();
        if (!Strings.isBlank(module()) && DataRegistry.modules().find(module()) == null) {
            throw new IllegalStateException("Web form '" + name() + "' refers to an unregistered DataModule '" + module() + "'.");
        }
        if (isCustom && Strings.isBlank(viewName) && !WebFormProviders.hasCustomProvider(name())) {
            throw new IllegalStateException("Custom web form '" + name() + "' requires a view or a registered provider.");
        }
    }
    /** Preserves unset template and module names when copying effective JSON properties. */
    @Override
    public void assign(IDef source) {
        super.assign(source);
        if (source instanceof WebFormDef form) {
            setViewName(form.viewName);
            setItemViewName(form.itemViewName);
            setModule(form.module);
        }
    }
    /** Copies this form and its resource and FactBox lists. */
    @Override
    public WebFormDef clone() {
        return (WebFormDef) super.clone();
    }
    /** Checks form access independently of module access. */
    public boolean canAccess(AppUser user) {
        return UserLevel.canAccess(user, securityLevel());
    }

    //  ● Properties
    /** Returns the default command display mode. */
    public CommandDisplayMode defaultDisplayMode() {
        return defaultDisplayMode;
    }
    /** Sets the default command display mode. */
    public WebFormDef setDefaultDisplayMode(CommandDisplayMode value) {
        Objects.requireNonNull(value, "defaultDisplayMode");
        if (defaultDisplayMode != value) {
            defaultDisplayMode = value;
            notifyPropertyChanged("defaultDisplayMode");
        }
        return this;
    }
    /** Returns the form template name. */
    public String viewName() {
        return Strings.isBlank(viewName) ? DEFAULT_VIEW_NAME : viewName;
    }
    /** Sets the form template name. */
    public WebFormDef setViewName(String value) {
        if (!Objects.equals(viewName, value)) {
            viewName = value;
            notifyPropertyChanged("viewName");
        }
        return this;
    }
    /** Returns the item template name. */
    public String itemViewName() {
        return Strings.isBlank(itemViewName) ? (isCustom ? "" : DEFAULT_ITEM_VIEW_NAME) : itemViewName;
    }
    /** Sets the item template name. */
    public WebFormDef setItemViewName(String value) {
        if (!Objects.equals(itemViewName, value)) {
            itemViewName = value;
            notifyPropertyChanged("itemViewName");
        }
        return this;
    }
    /** Returns the data module name. */
    public String module() {
        return Strings.isBlank(module) ? (isCustom ? "" : name()) : module;
    }
    /** Sets the data module name. */
    public WebFormDef setModule(String value) {
        if (!Objects.equals(module, value)) {
            module = value;
            notifyPropertyChanged("module");
        }
        return this;
    }
    /** Returns the navigation group. */
    public String group() {
        return Strings.isBlank(group) ? "General Forms" : group;
    }
    /** Sets the navigation group. */
    public WebFormDef setGroup(String value) {
        if (!Objects.equals(group, value)) {
            group = value;
            notifyPropertyChanged("group");
        }
        return this;
    }
    /** Returns the read-only flag. */
    @JsonProperty("IsReadOnly")
    public boolean isReadOnly() {
        return isReadOnly;
    }
    /** Sets the read-only flag. */
    @JsonProperty("IsReadOnly")
    public WebFormDef setReadOnly(boolean value) {
        if (isReadOnly != value) {
            isReadOnly = value;
            notifyPropertyChanged("isReadOnly");
        }
        return this;
    }
    /** Returns the custom form flag. */
    @JsonProperty("IsCustom")
    public boolean isCustom() {
        return isCustom;
    }
    /** Sets the custom form flag. */
    @JsonProperty("IsCustom")
    public WebFormDef setCustom(boolean value) {
        if (isCustom != value) {
            isCustom = value;
            notifyPropertyChanged("isCustom");
        }
        return this;
    }
    /** Returns the browser form class name. */
    public String jsFormClassType() {
        return Strings.isBlank(jsFormClassType) ? "" : jsFormClassType;
    }
    /** Sets the browser form class name. */
    public WebFormDef setJsFormClassType(String value) {
        if (!Objects.equals(jsFormClassType, value)) {
            jsFormClassType = value;
            notifyPropertyChanged("jsFormClassType");
        }
        return this;
    }
    /** Returns the browser data module class name. */
    public String jsDataModuleClassType() {
        return Strings.isBlank(jsDataModuleClassType) ? "" : jsDataModuleClassType;
    }
    /** Sets the browser data module class name. */
    public WebFormDef setJsDataModuleClassType(String value) {
        if (!Objects.equals(jsDataModuleClassType, value)) {
            jsDataModuleClassType = value;
            notifyPropertyChanged("jsDataModuleClassType");
        }
        return this;
    }
    /** Returns the required user level. */
    public UserLevel securityLevel() {
        return securityLevel;
    }
    /** Sets the required user level. */
    public WebFormDef setSecurityLevel(UserLevel value) {
        Objects.requireNonNull(value, "securityLevel");
        if (securityLevel != value) {
            securityLevel = value;
            notifyPropertyChanged("securityLevel");
        }
        return this;
    }

    //  ● Resources
    /** Returns the stylesheets in load order. */
    @JsonProperty
    public List<String> cssFiles() {
        return cssFiles;
    }
    /** Returns the scripts in load order. */
    @JsonProperty
    public List<String> javaScriptFiles() {
        return javaScriptFiles;
    }
    /** Returns the form's item FactBoxes in presentation order. */
    @JsonProperty
    public DefList<ItemFactBoxDef> factBoxes() {
        return factBoxes;
    }
}
