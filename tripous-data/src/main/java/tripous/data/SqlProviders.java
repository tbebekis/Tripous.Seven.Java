/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.data;

import java.util.Objects;

/** Provides shared SQL providers independently of the installed JDBC drivers. */
public final class SqlProviders {
    private static final SqlProviderSqlite sqlite = new SqlProviderSqlite();
    private static final SqlProviderPostgreSql postgreSql = new SqlProviderPostgreSql();
    private static final SqlProviderFirebird firebird = new SqlProviderFirebird();
    private static final SqlProviderMySql mySql = new SqlProviderMySql();
    private static final SqlProviderMsSql msSql = new SqlProviderMsSql();
    private static final SqlProviderOracle oracle = new SqlProviderOracle();

    //  ● Construction
    /** Prevents instantiation of the registry. */
    private SqlProviders() {
    }

    //  ● Lookup
    /** Returns the shared provider or throws if Tripous has no implementation for the server. */
    public static SqlProvider getSqlProvider(DbServerType serverType) {
        return switch (Objects.requireNonNull(serverType, "serverType")) {
            case Sqlite -> sqlite;
            case PostgreSql -> postgreSql;
            case Firebird -> firebird;
            case MySql -> mySql;
            case MsSql -> msSql;
            case Oracle -> oracle;
        };
    }
    /** Returns the shared SQLite provider. */
    public static SqlProviderSqlite sqlite() {
        return sqlite;
    }
    /** Returns the shared PostgreSQL provider. */
    public static SqlProviderPostgreSql postgreSql() {
        return postgreSql;
    }
    /** Returns the shared Firebird provider. */
    public static SqlProviderFirebird firebird() {
        return firebird;
    }
    /** Returns the shared MySQL provider. */
    public static SqlProviderMySql mySql() {
        return mySql;
    }
    /** Returns the shared SQL Server provider. */
    public static SqlProviderMsSql msSql() {
        return msSql;
    }
    /** Returns the shared Oracle provider. */
    public static SqlProviderOracle oracle() {
        return oracle;
    }
}
