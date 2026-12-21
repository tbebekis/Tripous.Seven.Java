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

/** Reports the operation that failed without embedding row values in the message. */
final class ExpressionEvaluationException extends TripousRuntimeException {
    @Serial
    private static final long serialVersionUID = 1L;
    private final int position;

    //  ● Construction
    /** Preserves the underlying failure and displays a one-based position. */
    ExpressionEvaluationException(ExpressionToken token, RuntimeException cause) {
        super(cause.getMessage() + " at position " + (token.start() + 1) + ".", cause);
        position = token.start();
        data().put("position", position);
    }

    //  ● Diagnostics
    /** Returns the zero-based UTF-16 offset of the failing operation. */
    int position() {
        return position;
    }
}
