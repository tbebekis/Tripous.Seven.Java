/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.data;

/** Firebird key declarations. Internal until the provider is ready for registration. */
final class SqlProviderFirebird extends SqlProvider {
    //  ● Properties
    /** Selects Firebird syntax during SQL scanning. */
    @Override
    public DbServerType serverType() {
        return DbServerType.Firebird;
    }
    /** Returns the Tripous strategy for integer keys. */
    @Override
    public OidMode oidMode() {
        return OidMode.AutoInc;
    }
    /** Named generators are available independently of the selected key strategy. */
    @Override
    public boolean supportsGenerators() {
        return true;
    }

    //  ● Locking
    /** Returns the Firebird query for reading a row for update. */
    @Override
    public String selectForUpdateSql(String tableName, String fieldName) {
        return lockingSelect(tableName, fieldName, "", " WITH LOCK");
    }

    //  ● SQL type definitions
    /** Returns the Unicode string type for text keys. */
    @Override
    public String nVarcharSql() {
        return "varchar";
    }
    /** Places the character set after the length clause. */
    @Override
    protected String nVarcharWithLengthSql(String lengthClause) {
        return super.nVarcharWithLengthSql(lengthClause) + " CHARACTER SET UTF8";
    }
}
