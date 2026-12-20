/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.data;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.sql.SQLException;
import java.util.Locale;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/** Optional read-only checks using the same environment variables as the C# suite. */
class DatabaseIntegrationTest {
    /** Runs one scalar through the registered provider without printing connection details. */
    @ParameterizedTest
    @EnumSource(value = DbServerType.class, mode = EnumSource.Mode.EXCLUDE, names = "Sqlite")
    void selectOne(DbServerType type) {
        String key = "TRIPOUS_TEST_" + type.name().toUpperCase(Locale.ROOT) + "_CONNECTION_STRING";
        String source = System.getenv(key);
        assumeTrue(source != null && !source.isBlank(), key + " is not configured.");
        try {
            SqlProviders.getSqlProvider(type);
        } catch (UnsupportedOperationException ex) {
            org.junit.jupiter.api.Assumptions.abort(type + " is not registered yet.");
        }
        String sql = switch (type) {
            case Oracle -> "SELECT 1 FROM DUAL";
            case Firebird -> "SELECT 1 FROM RDB$DATABASE";
            default -> "SELECT 1";
        };
        try {
            var info = new DbConnectionInfo();
            info.setDbServerType(type);
            info.setConnectionString(source);
            assertEquals("1", String.valueOf(new SqlStore(info).selectResult(sql)));
        } catch (SQLException | RuntimeException ex) {
            fail(type + " scalar check failed (" + ex.getClass().getSimpleName() + ").");
        }
    }
}
