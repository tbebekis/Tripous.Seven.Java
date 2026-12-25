/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.desktop.fx;

import java.util.Objects;

import tripous.data.ModuleDef;

/** Registers the desktop forms for system modules supplied by the application. */
public final class SystemFormDefs {
    //  ● Registration helpers
    /** Copies the module's title and access requirement into the new desktop definition. */
    private static FormDef registerTable(ModuleDef module, String name, String group, boolean readOnly,
                                         Class<? extends DataForm> formType) {
        Objects.requireNonNull(module, "module");
        return DesktopRegistry.addForm(name, module.titleKey(), module.name(), formType.getName(),
                group, null, readOnly, module.securityLevel());
    }

    //  ● Construction
    /** Prevents construction of this utility class. */
    private SystemFormDefs() {
    }

    //  ● System
    /** Registers the read-only system log. */
    public static FormDef registerSysLog(ModuleDef module) {
        return registerTable(module, "SysLog", "System", true, DataForm.class);
    }
    /** Registers the application user profile editor. */
    public static FormDef registerAppUsers(ModuleDef module) {
        return registerTable(module, "SysAppUsers", "System", false, SysAppUsersForm.class);
    }
    /** Registers the language editor. */
    public static FormDef registerLanguages(ModuleDef module) {
        return registerTable(module, "SysLang", "System", false, SysLanguagesForm.class);
    }
    /** Registers the company editor. */
    public static FormDef registerCompany(ModuleDef module) {
        return registerTable(module, "SysCompany", "System", false, DataForm.class);
    }

    //  ● Setup
    /** Registers the read-only configuration viewer. */
    public static FormDef registerSysConfig(ModuleDef module) {
        return registerTable(module, "SysConfig", "Setup", true, DataForm.class);
    }
    /** Registers the number series editor. */
    public static FormDef registerNumberSeries(ModuleDef module) {
        return registerTable(module, "SysNumberSeries", "Setup", false, DataForm.class);
    }
}
