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

/** Handles one browser request on a fresh instance supplied by the host. */
public abstract class AjaxOperation {
    //  ● Construction
    /** Allows concrete operations to receive their dependencies through their constructors. */
    protected AjaxOperation() {
    }

    //  ● Execution
    /** Returns the original string or null for a missing, null or non-string parameter. */
    protected String getStringParam(RemoteRequest request, String name) {
        return request.findParam(name) instanceof String text ? text : null;
    }
    /** Executes the operation and leaves exception handling to the calling controller. */
    public abstract RemoteResponse execute(RemoteRequest request, AjaxOperationContext context) throws Exception;
}
