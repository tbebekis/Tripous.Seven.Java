/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.data;

/** A named SQL input value. The name excludes the SQL prefix and the value may be null. */
public record SqlParam(String name, Object value) {
    //  ● Construction
    /** Rejects missing or blank names. */
    public SqlParam {
        if (name == null || name.isBlank()) {
            throw new IllegalArgumentException("A parameter name is required.");
        }
    }

    //  ● Diagnostics
    /** Avoids exposing the value in diagnostic output. */
    @Override
    public String toString() {
        return name;
    }
}
