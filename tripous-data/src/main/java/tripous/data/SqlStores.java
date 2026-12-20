/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.data;

/** Creates independent stores from explicit or registered connection descriptions. */
public final class SqlStores {
    //  ● Construction
    /** Prevents instantiation. */
    private SqlStores() {
    }

    //  ● Factories
    /** Resolves the current default connection for a new store. */
    public static SqlStore createDefaultSqlStore() {
        return createSqlStore(Db.getDefaultConnectionInfo());
    }
    /** Creates a store without opening a connection. */
    public static SqlStore createSqlStore(DbConnectionInfo connectionInfo) {
        return new SqlStore(connectionInfo);
    }
    /** Resolves a registered connection by name for a new store. */
    public static SqlStore createSqlStore(String connectionName) {
        return createSqlStore(Db.getConnectionInfo(connectionName));
    }
}
