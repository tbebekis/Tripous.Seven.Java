/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.data;

/** MySQL key declarations. Internal until the provider is ready for registration. */
final class SqlProviderMySql extends SqlProvider {
    //  ● Properties
    /** Selects MySQL syntax during SQL scanning. */
    @Override
    public DbServerType serverType() {
        return DbServerType.MySql;
    }
    /** Returns the Tripous strategy for integer keys. */
    @Override
    public OidMode oidMode() {
        return OidMode.AutoInc;
    }

    //  ● SQL expressions
    /** Returns the opening delimiter for object names. */
    @Override
    public String objectStartDelimiter() {
        return "`";
    }
    /** Returns the closing delimiter for object names. */
    @Override
    public String objectEndDelimiter() {
        return "`";
    }

    //  ● Locking
    /** Quotes object names while retaining the original parameter spelling. */
    @Override
    String lockingName(String name) {
        return quoteName(name);
    }
    /** Returns the MySql query for reading a row for update. */
    @Override
    public String selectForUpdateSql(String tableName, String fieldName) {
        return lockingSelect(tableName, fieldName, "", " FOR UPDATE");
    }

    //  ● SQL type definitions
    /** Returns the identity modifier for an explicitly typed integer. */
    @Override
    public String autoIncSql() {
        return "auto_increment";
    }
    /** Returns the Unicode string type for text keys. */
    @Override
    public String nVarcharSql() {
        return "varchar";
    }
    /** Places the character set after the length clause. */
    @Override
    protected String nVarcharWithLengthSql(String lengthClause) {
        return super.nVarcharWithLengthSql(lengthClause) + " CHARACTER SET utf8mb4";
    }
}
