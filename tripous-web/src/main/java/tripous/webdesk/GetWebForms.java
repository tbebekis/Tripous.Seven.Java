/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.webdesk;

import tripous.remoteops.RemoteRequest;
import tripous.remoteops.RemoteResponse;

import java.util.Map;

/** Lists the form summaries available to the current WebDesk user. */
@AjaxOperationAttribute("App.GetWebForms")
public final class GetWebForms extends AjaxOperation {
    //  ● Execution
    /** Returns only navigation metadata without rendering the forms. */
    @Override
    public RemoteResponse execute(RemoteRequest request, AjaxOperationContext context) {
        var user = context.userContext().currentUser();
        var forms = WebDeskRegistry.forms().stream()
                .filter(form -> WebDeskRegistry.canAccessForm(form, user))
                .map(form -> Map.of("Name", form.name(), "Title", form.title(), "Group", form.group()))
                .toList();
        var response = new RemoteResponse();
        response.setResult("WebForms", forms);
        return response;
    }
}
