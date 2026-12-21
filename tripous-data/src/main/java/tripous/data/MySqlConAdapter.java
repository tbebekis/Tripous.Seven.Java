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

/** Maps Tripous connection options to JDBC settings for MySql. */
public final class MySqlConAdapter extends DbConAdapter {
    //  ● Construction
    /** Registers MySQL input names and Connector/J properties. */
    public MySqlConAdapter() {
        super(List.of(
                new DbConPropDef(Server, null, "Server", true, "",
                        List.of("DataSource", "Data Source", "Host", "Address", "Addr", "Network Address"), List.of()),
                new DbConPropDef(Port, null, "Port", false, "3306", List.of(), List.of()),
                new DbConPropDef(Database, null, "Database", true, "", List.of("Initial Catalog"), List.of()),
                new DbConPropDef(UserId, "user", "User Id", true, "", List.of("UID", "User Id", "Username"), List.of()),
                new DbConPropDef(Password, "password", "Password", false, "", List.of("Pwd"), List.of()),
                new DbConPropDef(SslMode, "sslMode", "SSL Mode", false, "", List.of("SSL Mode"),
                        List.of("DISABLED", "PREFERRED", "REQUIRED", "VERIFY_CA", "VERIFY_IDENTITY")),
                new DbConPropDef(Charset, "characterEncoding", "Charset", false, "", List.of("Character Set"), List.of())));
    }

    //  ● Properties
    /** Returns the MySQL server type. */
    @Override
    public DbServerType serverType() {
        return DbServerType.MySql;
    }

    //  ● Tripous output
    /** Uses utf8mb4 for new MySQL connections. */
    @Override
    protected DbConProps createProperties(String server, String database, String userName, String password) {
        var props = super.createProperties(server, database, userName, password);
        props.add(new DbConProp(Charset, null, "utf8mb4"));
        return props;
    }

    //  ● JDBC output
    /** Builds the Connector/J URL without embedding credentials. */
    @Override
    protected String jdbcUrl(DbConProps props) {
        return "jdbc:mysql://" + endpoint(props) + "/" + encodedDatabase(props);
    }
}
