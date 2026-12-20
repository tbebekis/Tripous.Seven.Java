/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.tests;

import org.junit.jupiter.api.Test;
import tripous.data.DbServerType;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** Tests compatibility with C# Tripous connection settings. */
class DbServerTypeTest {
    //  ● Numeric representation
    /** Verifies each server type independently of declaration order. */
    @Test
    void matchesCSharpServerValues() {
        assertEquals(0, DbServerType.Sqlite.value());
        assertEquals(1, DbServerType.MsSql.value());
        assertEquals(2, DbServerType.MySql.value());
        assertEquals(3, DbServerType.PostgreSql.value());
        assertEquals(4, DbServerType.Firebird.value());
        assertEquals(5, DbServerType.Oracle.value());
    }
}
