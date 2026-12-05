/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.data;

import java.util.Objects;

/** Describes a named column and the Java type of its values. */
public record DataColumn<T>(String name, Class<T> type) {

    //  ● Construction
    /** Creates a column and validates its name and type. */
    public DataColumn {
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(type, "type");
        if (name.isBlank() || type.isPrimitive()) {
            throw new IllegalArgumentException("A column needs a name and a reference type");
        }
    }
}
