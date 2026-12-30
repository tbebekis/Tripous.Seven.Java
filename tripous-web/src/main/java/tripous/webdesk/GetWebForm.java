/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.webdesk;

import tripous.Strings;
import tripous.remoteops.RemoteRequest;
import tripous.remoteops.RemoteResponse;

/** Renders a single authorized WebDesk form through the registered provider. */
@AjaxOperationAttribute("App.GetWebForm")
public final class GetWebForm extends AjaxOperation {
    //  ● Execution
    /** Denies unknown and inaccessible forms alike before invoking any provider. */
    @Override
    public RemoteResponse execute(RemoteRequest request, AjaxOperationContext context) {
        String name = getStringParam(request, "WebFormName");
        var form = Strings.isBlank(name) ? null : WebDeskRegistry.findForm(name);
        if (!WebDeskRegistry.canAccessForm(form, context.userContext().currentUser())) {
            throw new SecurityException("Web form access denied.");
        }
        var provider = new WebFormProviderContext(form, context.controller(), context.userContext());
        var response = new RemoteResponse();
        response.setResult("Form", WebFormProviders.execute(provider));
        return response;
    }
}
