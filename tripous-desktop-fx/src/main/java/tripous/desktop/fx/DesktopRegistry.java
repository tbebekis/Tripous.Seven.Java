/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.desktop.fx;

import tripous.DefList;
import tripous.UserLevel;

/** Registers desktop form definitions by case-insensitive name. */
public final class DesktopRegistry {
    private static final DefList<FormDef> forms = new DefList<>(FormDef.class);

    //  ● Validation
    /** Requires an explicit registration name before applying descriptor defaults. */
    private static void checkName(String name) {
        if (name == null || name.isBlank()) {
            throw new IllegalArgumentException("A form name is required.");
        }
    }

    //  ● Construction
    /** Prevents construction of the application registry. */
    private DesktopRegistry() {
    }

    //  ● Form creation
    /** Creates an unbound data form from a registration name. */
    public static DataForm createDataForm(String name) {
        return forms.get(name).create();
    }

    //  ● Registration
    /** Returns the live collection of registered forms. */
    public static DefList<FormDef> forms() {
        return forms;
    }
    /** Registers a form for a module of the same name. */
    public static FormDef addForm(String name) {
        return addForm(name, null);
    }
    /** Registers a form with a title key and the default module. */
    public static FormDef addForm(String name, String titleKey) {
        return addForm(name, titleKey, null, null, null, null, false, UserLevel.None);
    }
    /** Registers a form for a module in a navigation group. */
    public static FormDef addForm(String name, String module, String group) {
        return addForm(name, module, null, group);
    }
    /** Registers a custom form for a module in a navigation group. */
    public static FormDef addForm(String name, String module, String className, String group) {
        return addForm(name, module, className, null, group);
    }
    /** Registers a custom form with the desktop convenience argument order. */
    public static FormDef addForm(String name, String module, String className, String titleKey, String group) {
        return addForm(name, titleKey, module, className, group, null, false, UserLevel.None);
    }
    /** Registers a complete definition, rejecting duplicate names before publication. */
    public static FormDef addForm(String name, String titleKey, String module, String className,
            String group, String itemClassName, boolean isReadOnly, UserLevel securityLevel) {
        checkName(name);
        if (forms.containsName(name)) {
            throw new IllegalStateException("Form '" + name + "' is already registered.");
        }
        var form = new FormDef();
        form.setName(name);
        form.setTitleKey(titleKey);
        form.setModule(module == null || module.isBlank() ? name : module);
        form.setClassName(className).setGroup(group).setItemClassName(itemClassName).setReadOnly(isReadOnly);
        if (securityLevel != null) {
            form.setSecurityLevel(securityLevel);
        }
        forms.add(form);
        return form;
    }

    //  ● Registration and updates
    /** Finds the existing form or registers it with the defaults. */
    public static FormDef addOrUpdateForm(String name) {
        return addOrUpdateForm(name, null);
    }
    /** Registers a form or updates its title key when supplied. */
    public static FormDef addOrUpdateForm(String name, String titleKey) {
        return addOrUpdateForm(name, titleKey, null, null, null, null, null, null);
    }
    /** Updates only supplied properties in place. Null keeps a value and a blank string restores its default. */
    public static FormDef addOrUpdateForm(String name, String titleKey, String module, String className,
            String group, String itemClassName, Boolean isReadOnly, UserLevel securityLevel) {
        checkName(name);
        var form = forms.find(name);
        if (form == null) {
            return addForm(name, titleKey, module, className, group, itemClassName,
                    Boolean.TRUE.equals(isReadOnly), securityLevel);
        }
        if (titleKey != null) {
            form.setTitleKey(titleKey);
        }
        if (module != null) {
            form.setModule(module);
        }
        if (className != null) {
            form.setClassName(className);
        }
        if (group != null) {
            form.setGroup(group);
        }
        if (itemClassName != null) {
            form.setItemClassName(itemClassName);
        }
        if (isReadOnly != null) {
            form.setReadOnly(isReadOnly);
        }
        if (securityLevel != null) {
            form.setSecurityLevel(securityLevel);
        }
        return form;
    }
}
