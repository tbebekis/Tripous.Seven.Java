/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.webdesk;

import tripous.AppUser;
import tripous.Strings;
import tripous.data.DataRegistry;
import tripous.data.JsonLocatorDef;
import tripous.remoteops.RemoteOperations;
import tripous.remoteops.RemoteRequest;
import tripous.remoteops.RemoteResponse;

/** Resolves WebDesk locator metadata and executes searches through RemoteOps. */
@AjaxOperationAttribute("Locator.GetInfo")
@AjaxOperationAttribute("Locator.Execute")
public final class LocatorOperation extends AjaxOperation {
    //  ● Access
    /** Returns the first accessible form of an accessible module, or null if none exists. */
    private static WebFormDef findForm(String moduleName, AppUser user) {
        var module = Strings.isBlank(moduleName) ? null : DataRegistry.modules().find(moduleName);
        if (module == null || !module.canAccess(user)) {
            return null;
        }
        return WebDeskRegistry.forms().stream()
                .filter(form -> module.name().equalsIgnoreCase(form.module()) && form.canAccess(user))
                .findFirst().orElse(null);
    }

    //  ● Execution
    /** Checks the source and maps the returned locator's target without changing its registered definition. */
    @Override
    public RemoteResponse execute(RemoteRequest request, AjaxOperationContext context) {
        var user = context.userContext().currentUser();
        if (findForm(getStringParam(request, "ModuleName"), user) == null) {
            throw new SecurityException("Locator access denied.");
        }
        var response = RemoteOperations.execute(request, context.userContext());
        if (response.findResult("Locator") instanceof JsonLocatorDef locator) {
            var target = findForm(locator.form(), user);
            locator.setWebForm(target == null ? "" : target.name());
            locator.setForm(locator.webForm());
        }
        return response;
    }
}
