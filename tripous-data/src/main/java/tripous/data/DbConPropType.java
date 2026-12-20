/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.data;

/** Logical connection properties with the numeric values used by C# Tripous. */
public enum DbConPropType {
    Server(0),
    Port(1),
    Database(2),
    UserId(3),
    Password(4),
    IntegratedSecurity(5),
    TrustServerCertificate(6),
    SslMode(7),
    Charset(8),
    /** An additional driver option identified by its original keyword. */
    Other(9);

    private final int value;

    //  ● Construction
    /** Associates the property type with its C# numeric value. */
    DbConPropType(int value) {
        this.value = value;
    }

    //  ● Numeric representation
    /** Returns the stable numeric value shared with C# Tripous. */
    public int value() {
        return value;
    }
}
