/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous;

/** Identity and company selected by the host for a request or session. */
public final class UserContext {
    private final AppUser currentUser;
    private final String companyId;
    private final String sessionId;

    //  ● Construction
    /** Creates a context without a selected company or session ID. */
    public UserContext(AppUser currentUser) {
        this(currentUser, null, null);
    }
    /** Creates a context for the selected company. */
    public UserContext(AppUser currentUser, String companyId) {
        this(currentUser, companyId, null);
    }
    /** Creates a context with the optional company and session IDs supplied by the host. */
    public UserContext(AppUser currentUser, String companyId, String sessionId) {
        this.currentUser = currentUser;
        this.companyId = companyId;
        this.sessionId = sessionId;
    }

    //  ● Identity
    /** Returns the user supplied by the host. */
    public AppUser currentUser() {
        return currentUser;
    }
    /** Returns the selected company ID, if any. */
    public String companyId() {
        return companyId;
    }
    /** Returns the authenticated session ID, if any. */
    public String sessionId() {
        return sessionId;
    }
}
