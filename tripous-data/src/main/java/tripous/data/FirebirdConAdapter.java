/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.data;

import java.util.List;

import static tripous.data.DbConPropType.*;

/** Maps Tripous connection options to JDBC settings for Firebird. */
public final class FirebirdConAdapter extends DbConAdapter {
    //  ● Construction
    /** Registers Firebird input names and Jaybird properties. */
    public FirebirdConAdapter() {
        super(List.of(
                new DbConPropDef(Server, null, "Server", true, "",
                        List.of("DataSource", "Data Source", "Host"), List.of()),
                new DbConPropDef(Port, null, "Port", false, "3050", List.of(), List.of()),
                new DbConPropDef(Database, null, "Database", true, "", List.of("Initial Catalog"), List.of()),
                new DbConPropDef(UserId, "user", "User", true, "", List.of("User Id", "UID", "Username"), List.of()),
                new DbConPropDef(Password, "password", "Password", false, "", List.of("Pwd"), List.of()),
                new DbConPropDef(Charset, "encoding", "Charset", false, "UTF8",
                        List.of("Character Set", "lc_ctype"), List.of())));
    }

    //  ● Properties
    /** Returns the Firebird server type. */
    @Override
    public DbServerType serverType() {
        return DbServerType.Firebird;
    }

    //  ● Tripous output
    /** Uses UTF8 for new Firebird connections. */
    @Override
    protected DbConProps createProperties(String server, String database, String userName, String password) {
        var props = super.createProperties(server, database, userName, password);
        props.add(new DbConProp(Charset, null, "UTF8"));
        return props;
    }

    //  ● JDBC output
    /** Preserves the leading slash of an absolute server-side database path. */
    @Override
    protected String jdbcUrl(DbConProps props) {
        String path = props.hasProp(Database) ? props.getValue(Database) : "";
        if (path.contains("?")) {
            throw new IllegalArgumentException("A Firebird database path cannot contain a JDBC query.");
        }
        return "jdbc:firebirdsql://" + endpoint(props) + "/" + path;
    }
}
