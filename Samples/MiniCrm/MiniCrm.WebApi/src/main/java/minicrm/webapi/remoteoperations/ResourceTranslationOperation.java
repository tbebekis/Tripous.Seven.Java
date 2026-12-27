/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package minicrm.webapi.remoteoperations;

import tripous.AppUser;
import tripous.remoteops.RemoteOperation;

/** Applies the same translation permission to metadata and editor operations. */
abstract class ResourceTranslationOperation extends RemoteOperation {
    //  ● Access
    /** Only active administrators and God users may edit the translation table. */
    static boolean canEdit(AppUser user) {
        return user != null && user.isActive() && (user.isAdmin() || user.isGod());
    }
    /** Checks access before any translation query or write. */
    protected final void checkAccess() {
        if (!canEdit(userContext() == null ? null : userContext().currentUser()))
            throw new SecurityException("Administrator access is required to edit translations.");
    }
}
