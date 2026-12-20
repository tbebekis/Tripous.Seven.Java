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
    None,
    /** Obtain the identifier from a sequence or generator before the insert. */
    Generator,
    /** Retrieve a database-generated identifier during or after the insert. */
    AutoInc
}
