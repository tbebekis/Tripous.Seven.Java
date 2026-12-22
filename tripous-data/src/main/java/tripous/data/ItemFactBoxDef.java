/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.data;

import tripous.BaseDef;
import tripous.JsonProperty;
import tripous.TypeStore;

import java.lang.reflect.Modifier;
import java.util.Objects;

/** Declares one item FactBox and the optional desktop and web renderers for its data. */
public class ItemFactBoxDef extends BaseDef {
    static {
        TypeStore.register(ItemInfoFactBoxProvider.class);
        TypeStore.register(DataModuleStructureFactBoxProvider.class);
    }

    private String providerClassName;
    private String desktopControlClassName;
    private String webViewName;
    private boolean isVisible = true;

    //  ● Construction
    /** Creates a visible FactBox declaration. */
    public ItemFactBoxDef() {
    }

    //  ● Descriptor operations
    /** Creates a fresh provider through the application type registry. */
    public ItemFactBoxProvider createProvider() {
        return TypeStore.createInstance(providerClassName, ItemFactBoxProvider.class);
    }
    /** Checks the registered provider without executing its constructor. */
    @Override
    public void checkDescriptor() {
        super.checkDescriptor();
        var type = TypeStore.find(providerClassName);
        if (type == null || !ItemFactBoxProvider.class.isAssignableFrom(type)
                || Modifier.isAbstract(type.getModifiers()) || !Modifier.isPublic(type.getModifiers())
                || type.getTypeParameters().length != 0) {
            throw new IllegalStateException("FactBox '" + name() + "' has an invalid provider '" + providerClassName + "'.");
        }
        try {
            type.getConstructor();
        } catch (NoSuchMethodException ex) {
            throw new IllegalStateException("FactBox provider '" + providerClassName
                    + "' needs a public no-argument constructor.", ex);
        }
    }

    //  ● Properties
    /** Returns the registered provider name. */
    public String providerClassName() {
        return providerClassName;
    }
    /** Sets the registered provider name. */
    public ItemFactBoxDef setProviderClassName(String value) {
        if (!Objects.equals(providerClassName, value)) {
            providerClassName = value;
            notifyPropertyChanged("providerClassName");
        }
        return this;
    }
    /** Returns the optional desktop control name. */
    public String desktopControlClassName() {
        return desktopControlClassName;
    }
    /** Sets the optional desktop control name. */
    public ItemFactBoxDef setDesktopControlClassName(String value) {
        if (!Objects.equals(desktopControlClassName, value)) {
            desktopControlClassName = value;
            notifyPropertyChanged("desktopControlClassName");
        }
        return this;
    }
    /** Returns the optional web view name. */
    public String webViewName() {
        return webViewName;
    }
    /** Sets the optional web view name. */
    public ItemFactBoxDef setWebViewName(String value) {
        if (!Objects.equals(webViewName, value)) {
            webViewName = value;
            notifyPropertyChanged("webViewName");
        }
        return this;
    }
    /** Returns whether the module should request this FactBox. */
    @JsonProperty("IsVisible")
    public boolean isVisible() {
        return isVisible;
    }
    /** Includes or excludes this FactBox from subsequent requests. */
    @JsonProperty("IsVisible")
    public ItemFactBoxDef setVisible(boolean value) {
        if (isVisible != value) {
            isVisible = value;
            notifyPropertyChanged("isVisible");
        }
        return this;
    }
}
