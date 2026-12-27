/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package minicrm.webapi.remoteoperations;

import tripous.data.SqlStores;
import tripous.data.SysStrResLocalizer;
import tripous.remoteops.*;

/** Returns localized resources and the current account capabilities. */
@RemoteOperationName("App.GetStringResources")
public final class GetStringResourcesOperation extends RemoteOperation {
    //  ● Construction
    /** Creates the handler for App.GetStringResources. */
    public GetStringResourcesOperation() {
    }

    //  ● Execution
    /** Returns localized resources and the current account capabilities. */
    @Override
    public RemoteResponse execute(RemoteRequest request) {
        var user = userContext() == null ? null : userContext().currentUser();
        if (user == null || !user.isActive())
            throw new SecurityException("An active session is required.");
        var localizer = new SysStrResLocalizer(SqlStores.createDefaultSqlStore());
        var result = new RemoteResponse();
        result.setResult("StringResources", localizer.getResources(user.cultureCode()));
        result.setResult("CultureCode", user.cultureCode());
        result.setResult("UserLevel", user.userLevel().name());
        result.setResult("CanEditTranslations", ResourceTranslationOperation.canEdit(user));
        return result;
    }
}
