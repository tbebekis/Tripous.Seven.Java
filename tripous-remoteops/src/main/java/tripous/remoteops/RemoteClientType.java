/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.remoteops;

/** Identifies the kind of client making a request. JSON uses the constant names. */
public enum RemoteClientType {
    Unknown(0),
    Desktop(1),
    Mobile(2),
    Web(3),
    Wasm(4);

    private final int value;

    //  ● Construction
    /** Associates the client type with its C# code. */
    RemoteClientType(int value) {
        this.value = value;
    }

    //  ● Numeric representation
    /** Returns the stable value shared with C#. */
    public int value() {
        return value;
    }
}
