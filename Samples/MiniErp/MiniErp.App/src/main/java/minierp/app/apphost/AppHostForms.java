/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package minierp.app.apphost;

import java.sql.SQLException;
import java.util.NoSuchElementException;

import javafx.application.Platform;
import tripous.Command;
import tripous.UserContext;
import tripous.desktop.fx.*;

/** Opens modules from the authenticated registry. */
final class AppHostForms {
    //  ● Construction
    /** Prevents instantiation. */
    private AppHostForms() {
    }

    //  ● Forms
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
