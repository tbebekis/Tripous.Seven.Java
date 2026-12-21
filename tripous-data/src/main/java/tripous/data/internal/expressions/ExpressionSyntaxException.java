/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.data.internal.expressions;

import tripous.TripousRuntimeException;

import java.io.Serial;

/** Reports an expression error without copying the expression into the message. */
final class ExpressionSyntaxException extends TripousRuntimeException {
    @Serial
    private static final long serialVersionUID = 1L;
    private final int position;

    //  ● Construction
    /** Accepts a zero-based UTF-16 offset and displays a one-based position. */
    ExpressionSyntaxException(String message, int position) {
        super(message + " at position " + (position + 1) + ".");
        this.position = position;
        data().put("position", position);
    }

    //  ● Diagnostics
    /** Returns the zero-based source offset, including the end offset for missing input. */
    int position() {
        return position;
    }
}
