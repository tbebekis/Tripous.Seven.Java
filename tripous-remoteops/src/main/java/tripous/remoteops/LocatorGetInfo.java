/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.remoteops;

import tripous.data.JsonLocatorDef;

/** Returns the locator metadata and the reference field's mapping plan. */
@RemoteOperationName("Locator.GetInfo")
public class LocatorGetInfo extends LocatorRemoteOperation {
    //  ● Construction
    /** Creates a metadata handler. */
    public LocatorGetInfo() {
    }

    //  ● Execution
    /** Returns separate Locator and MapPlan results, including the registered actions. */
    @Override
    public RemoteResponse execute(RemoteRequest request) {
        var locator = getLocator(request);
        var response = new RemoteResponse();
        response.setResult("Locator", new JsonLocatorDef(locator.definition()));
        response.setResult("MapPlan", locator.plan());
        return response;
    }
}
