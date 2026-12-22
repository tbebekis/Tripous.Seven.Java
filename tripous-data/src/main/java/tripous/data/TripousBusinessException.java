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

/** Signals a business rule violation whose message may be displayed to the user. */
public class TripousBusinessException extends TripousRuntimeException {
    @Serial
    private static final long serialVersionUID = 1L;

    //  ● Construction
    /** Creates a business exception without a detail message. */
    public TripousBusinessException() {
    }
    /** Supplies a user-facing explanation of the violated rule. */
    public TripousBusinessException(String message) {
        super(message);
    }
    /** Preserves the underlying failure separately from the user-facing message. */
    public TripousBusinessException(String message, Throwable cause) {
        super(message, cause);
    }
}
