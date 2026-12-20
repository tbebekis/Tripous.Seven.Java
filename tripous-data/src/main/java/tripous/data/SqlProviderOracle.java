/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.data;

/** Oracle key declarations. Internal until the provider is ready for registration. */
final class SqlProviderOracle extends SqlProvider {
    //  ● Properties
    /** Selects Oracle syntax during SQL scanning. */
    @Override
    public DbServerType serverType() {
        return DbServerType.Oracle;
    }
    /** Returns the Tripous strategy for integer keys. */
    @Override
    public OidMode oidMode() {
        return OidMode.Generator;
    }
    /** Named generators are available independently of the selected key strategy. */
    @Override
    public boolean supportsGenerators() {
        return true;
    }
    /** Tripous uses Oracle sequences even when identity DDL is available. */
    @Override
    public boolean supportsAutoIncFields() {
        return false;
    }

    //  ● SQL expressions
    /** Quotes Oracle identifiers using the conventional uppercase spelling. */
    @Override
    public String quoteName(String name) {
        if (name == null || name.isBlank()) {
            throw new IllegalArgumentException("An object name is required.");
        }
        return super.quoteName(name.toUpperCase(java.util.Locale.ROOT));
    }

    //  ● Locking
    /** Quotes object names while retaining the original parameter spelling. */
    @Override
    String lockingName(String name) {
        return quoteName(name);
    }
    /** Returns the Oracle query for reading a row for update. */
    @Override
    public String selectForUpdateSql(String tableName, String fieldName) {
        return lockingSelect(tableName, fieldName, "", " FOR UPDATE");
    }

    //  ● SQL type definitions
    /** Represents a signed 64-bit key. */
    @Override
    public String int64Sql() {
        return "number(19,0)";
    }
    /** Returns the Unicode string type for text keys. */
    @Override
    public String nVarcharSql() {
        return "nvarchar2";
    }
}
