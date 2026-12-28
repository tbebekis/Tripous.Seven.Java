/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.samples;

import java.sql.SQLException;

/** Supplies the application's first-account setup routine to an unattended installer. */
@FunctionalInterface
public interface FirstAccountCreator {
    /** Creates the first account if the application still needs one. */
    void create(String userName, String fullName, String password) throws SQLException;
}
