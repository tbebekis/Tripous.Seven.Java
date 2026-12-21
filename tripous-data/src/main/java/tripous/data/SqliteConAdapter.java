/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.data;

import java.util.List;

/** Maps a SQLite file name or memory database and its options to JDBC settings. */
public final class SqliteConAdapter extends DbConAdapter {
    //  ● Construction
    /** Accepts the Tripous and C# SQLite spellings for the database and password. */
    public SqliteConAdapter() {
        super(List.of(
                new DbConPropDef(DbConPropType.Database, null, "File Path", true, "",
                        List.of("Data Source", "DataSource", "Filename"), List.of()),
                new DbConPropDef(DbConPropType.Password, "password", "Password", false, "",
                        List.of("Pwd"), List.of())));
    }

    //  ● Properties
    /** Returns the SQLite server type. */
    @Override
    public DbServerType serverType() {
        return DbServerType.Sqlite;
    }

    //  ● Tripous output
    /** Uses only the required database path and optional password. */
    @Override
    protected DbConProps createProperties(String server, String database, String userName, String password) {
        if (database == null || database.isBlank()) {
            throw new IllegalArgumentException("A SQLite database path is required.");
        }
        return super.createProperties(null, database, null, password);
    }

    //  ● JDBC output
    /** Leaves an absent or empty database name empty without adding a default path. */
    @Override
    protected String jdbcUrl(DbConProps props) {
        DbConProp database = props.find(DbConPropType.Database);
        return "jdbc:sqlite:" + (database == null || database.value() == null ? "" : database.value());
    }
}
