/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.webdesk;

import tripous.Strings;
import tripous.data.DataRegistry;
import tripous.remoteops.RemoteOperations;
import tripous.remoteops.RemoteRequest;
import tripous.remoteops.RemoteResponse;

/** Applies WebDesk form permissions before dispatching a registered module request. */
@AjaxOperationAttribute("DataModule.Initialize")
@AjaxOperationAttribute("DataModule.SelectList")
@AjaxOperationAttribute("DataModule.Edit")
@AjaxOperationAttribute("DataModule.GetFactBoxes")
@AjaxOperationAttribute("DataModule.Insert")
@AjaxOperationAttribute("DataModule.Commit")
@AjaxOperationAttribute("DataModule.Delete")
public final class DataModuleAjaxOperations extends AjaxOperation {
    //  ● Execution
    /** Requires a matching accessible form, writable for insert, commit and delete. */
    @Override
    public RemoteResponse execute(RemoteRequest request, AjaxOperationContext context) {
        String moduleName = getStringParam(request, "ModuleName");
        String formName = getStringParam(request, "WebFormName");
        var user = context.userContext().currentUser();
        var module = Strings.isBlank(moduleName) ? null : DataRegistry.modules().find(moduleName);
        if (module == null || !module.canAccess(user)) {
            throw new SecurityException("Data module access denied.");
        }
        String operation = request.operationName();
        boolean write = "DataModule.Insert".equalsIgnoreCase(operation)
                || "DataModule.Commit".equalsIgnoreCase(operation)
                || "DataModule.Delete".equalsIgnoreCase(operation);
        boolean allowed = WebDeskRegistry.forms().stream().anyMatch(form ->
                module.name().equalsIgnoreCase(form.module())
                && (Strings.isBlank(formName) || form.name().equalsIgnoreCase(formName))
                && form.canAccess(user) && (!write || !form.isReadOnly()));
        if (!allowed) {
            throw new SecurityException("Web form access denied.");
        }
        return RemoteOperations.execute(request, context.userContext());
    }
}
