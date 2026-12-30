/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.webtests;

import tripous.remoteops.RemoteRequest;
import tripous.remoteops.RemoteResponse;
import tripous.webdesk.AjaxOperation;
import tripous.webdesk.AjaxOperationAttribute;
import tripous.webdesk.AjaxOperationContext;

/** Exercises successful dispatch, business failure and denied access. */
@AjaxOperationAttribute("Test.Echo")
@AjaxOperationAttribute("Test.Fail")
@AjaxOperationAttribute("Test.Deny")
public final class TestOperation extends AjaxOperation {
    //  ● Execution
    /** Reports the effective request and user for browser verification. */
    @Override
    public RemoteResponse execute(RemoteRequest request, AjaxOperationContext context) {
        if ("Test.Deny".equalsIgnoreCase(request.operationName())) {
            throw new SecurityException("Internal denial");
        }
        var result = new RemoteResponse();
        if ("Test.Fail".equalsIgnoreCase(request.operationName())) {
            result.setIsSuccess(false);
            result.setErrorText("Internal failure");
        }
        result.setResult("User", context.userContext().currentUser().userName());
        result.setResult("Id", request.id());
        result.setResult("ClientType", request.clientType().name());
        result.setResult("Message", getStringParam(request, "Message"));
        return result;
    }
}
