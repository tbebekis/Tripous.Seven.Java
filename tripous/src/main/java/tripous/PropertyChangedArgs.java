/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous;

import java.util.Objects;

/** Identifies the source and Java property name of a change. */
public record PropertyChangedArgs(Object source, String propertyName) {
    //  ● Construction
    /** Creates a notification for a property whose effective value changed. */
    public PropertyChangedArgs {
        Objects.requireNonNull(source, "source");
        Objects.requireNonNull(propertyName, "propertyName");
    }
}
