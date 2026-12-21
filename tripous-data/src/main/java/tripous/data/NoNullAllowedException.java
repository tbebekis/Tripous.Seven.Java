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

/** Raised when a required column would contain a null value. */
public class NoNullAllowedException extends TripousRuntimeException {
    @Serial
    private static final long serialVersionUID = 1L;

    //  ● Construction
    /** Identifies the required column without exposing row contents. */
    public NoNullAllowedException(String columnName) {
        super("Column '" + columnName + "' does not allow null values.");
        data().put("column", columnName);
    }
}
