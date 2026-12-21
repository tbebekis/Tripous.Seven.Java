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

/** Raised when an edit targets a read-only column of an attached row. */
public class ReadOnlyException extends TripousRuntimeException {
    @Serial
    private static final long serialVersionUID = 1L;

    //  ● Construction
    /** Identifies the protected column without including the attempted value. */
    public ReadOnlyException(String columnName) {
        super("Column '" + columnName + "' is read-only.");
    }
}
