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

/** Loads a lookup referenced by an accessible WebDesk data form. */
@AjaxOperationAttribute("Lookup.GetList")
public final class GetLookupList extends AjaxOperation {
    //  ● Execution
    /** Binds the request to the first authorized field, replacing any browser-supplied reference. */
    @Override
    public RemoteResponse execute(RemoteRequest request, AjaxOperationContext context) {
        String name = getStringParam(request, "LookupName");
        if (Strings.isBlank(name)) {
            throw new SecurityException("Lookup access denied.");
        }
        var user = context.userContext().currentUser();
        for (var form : WebDeskRegistry.forms()) {
            if (Strings.isBlank(form.module()) || !form.canAccess(user)) {
                continue;
            }
            var module = DataRegistry.modules().find(form.module());
            if (module == null || !module.canAccess(user)) {
                continue;
            }
            for (var table : module.getTables()) {
                for (var field : table.fields()) {
                    if (name.equalsIgnoreCase(field.lookupSource())) {
                        request.setParam("ModuleName", module.name());
                        request.setParam("TableName", table.name());
                        request.setParam("ReferenceField", field.name());
                        return RemoteOperations.execute(request, context.userContext());
                    }
                }
            }
        }
        throw new SecurityException("Lookup access denied.");
    }
}
