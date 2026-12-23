/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.data;

/** How Tripous obtains integer keys. String keys are independent of this choice. */
public enum OidMode {
    /** No integer key strategy is selected. */
    None(0),
    /** Obtain the identifier from a sequence or generator before the insert. */
    Generator(1),
    /** Retrieve a database-generated identifier during or after the insert. */
    AutoInc(2);

    private final int value;

    //  ● Construction
    /** Associates the constant with its explicit C# value. */
    OidMode(int value) {
        this.value = value;
    }

    //  ● Numeric representation
    /** Returns the stable value shared with C#. */
    public int value() {
        return value;
    }
}
