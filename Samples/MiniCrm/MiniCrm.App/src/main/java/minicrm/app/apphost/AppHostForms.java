/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package minicrm.app.apphost;

import java.sql.SQLException;
import java.util.NoSuchElementException;

import javafx.application.Platform;
import minicrm.app.CrmAppUsersForm;
import tripous.Command;
import tripous.TypeStore;
import tripous.UserContext;
import tripous.data.DataRegistry;
import tripous.desktop.fx.*;

/** Selects local form types and opens modules from the authenticated registry. */
final class AppHostForms {
    //  ● Construction
    /** Prevents instantiation. */
    private AppHostForms() {
    }

    //  ● Forms
    /** Completes desktop metadata before exporting the session packet. */
    static void registerForms() {
        TypeStore.register(CrmAppUsersForm.class);
        var modules = DataRegistry.modules();
        SystemFormDefs.registerAppUsers(modules.get("SysAppUsers")).setClassName(CrmAppUsersForm.class.getName());
        SystemFormDefs.registerLanguages(modules.get("SysLang"));
        SystemFormDefs.registerSysLog(modules.get("SysLog"));
        SystemFormDefs.registerNumberSeries(modules.get("SysNumberSeries"));
        DesktopRegistry.addForm("ActivityType", "ActivityType", null, "Activity Types", "Setup");
        DesktopRegistry.addForm("Customer", "Customer", null, "Customers", "CRM");
        modules.get("Customer").factBoxes().get("Structure")
                .setDesktopControlClassName(ItemStructureFactBoxControl.class.getName());
        DesktopRegistry.addForm("Contact", "Contact", null, "Contacts", "CRM");
        DesktopRegistry.addForm("Activity", "Activity", null, "Activities", "CRM");
        DesktopRegistry.forms().updateReferences();
    }
    /** Reuses an existing tab or creates a local data source owned by the new opening. */
    static DataForm showForm(Command command, UserContext context) {
        String name = command.definition().form();
        var pager = AppHost.contentHandler();
        var existing = pager.findTabItem(name);
        if (existing != null) {
            pager.pager().getSelectionModel().select(existing);
            return (DataForm) existing.getContent();
        }
        var registry = AppHost.sessionRegistry();
        var definition = registry.findForm(name);
        if (definition == null) {
            throw new NoSuchElementException("Form '" + name + "' was not found.");
        }
        try {
            var module = registry.findModule(definition.module()).create(context);
            try {
                var opening = DataFormContext.createWithDataSource(name, module, AppHost.mainWindow(), registry);
                opening.setUserContext(context);
                var form = pager.showDataForm(opening);
                // Let the form detach its bindings before releasing the source.
                form.parentTabPage().contentProperty().addListener((property, previous, current) -> {
                    if (previous == form) {
                        Platform.runLater(module::close);
                    }
                });
                return form;
            } catch (RuntimeException | Error failure) {
                module.close();
                throw failure;
            }
        } catch (SQLException failure) {
            throw new TripousDesktopException(failure);
        }
    }
}
