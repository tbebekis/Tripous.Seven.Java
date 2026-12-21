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
import java.util.List;

/** Identifies an indirect cycle in the candidate expression graph. */
final class ExpressionCycleException extends TripousRuntimeException {
    @Serial
    private static final long serialVersionUID = 1L;
    private final List<String> path;

    //  ● Construction
    /** Records a closed path in which each column references the next one. */
    ExpressionCycleException(List<String> path) {
        super("Circular expression dependency: " + String.join(" -> ", path));
        this.path = List.copyOf(path);
        data().put("path", this.path);
    }

    //  ● Diagnostics
    /** Returns the cycle without any downstream columns blocked by it. */
    List<String> path() {
        return path;
    }
}
