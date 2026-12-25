/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.desktop.fx;

import java.io.Serial;

import tripous.TripousRuntimeException;

/** Reports errors in Tripous desktop services and user interface components. */
public class TripousDesktopException extends TripousRuntimeException {
    @Serial
    private static final long serialVersionUID = 1L;

    //  ● Construction
    /** Creates a desktop exception without a detail message. */
    public TripousDesktopException() {
    }
    /** Describes the desktop operation that failed. */
    public TripousDesktopException(String message) {
        super(message);
    }
    /** Preserves the original failure and its message. */
    public TripousDesktopException(Throwable cause) {
        super(cause);
    }
    /** Adds desktop context while retaining the original failure. */
    public TripousDesktopException(String message, Throwable cause) {
        super(message, cause);
    }
}
