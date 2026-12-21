/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.data;

import tripous.TripousRuntimeException;

import java.io.Serial;

/** Signals a failed optimistic version check on an item. */
public class RowVersionConflictException extends TripousRuntimeException {
    @Serial
    private static final long serialVersionUID = 1L;

    //  ● Construction
    /** Identifies the table whose item changed or disappeared. */
    public RowVersionConflictException(String tableName) {
        super("The item in table '" + tableName + "' was changed or deleted by another operation.");
        data().put("tableName", tableName);
    }
}
