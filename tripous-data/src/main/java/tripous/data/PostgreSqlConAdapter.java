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

/** Maps Tripous connection options to JDBC settings for PostgreSql. */
public final class PostgreSqlConAdapter extends DbConAdapter {
    //  ● Construction
    /** Registers PostgreSQL input names and pgJDBC properties. */
    public PostgreSqlConAdapter() {
        super(List.of(
                new DbConPropDef(Server, null, "Host", true, "",
                        List.of("Host", "DataSource", "Data Source"), List.of()),
                new DbConPropDef(Port, null, "Port", false, "5432", List.of(), List.of()),
                new DbConPropDef(Database, null, "Database", true, "", List.of("Initial Catalog"), List.of()),
                new DbConPropDef(UserId, "user", "Username", true, "", List.of("User Id", "UID", "Username"), List.of()),
                new DbConPropDef(Password, "password", "Password", false, "", List.of("Pwd"), List.of()),
                new DbConPropDef(SslMode, "sslmode", "SSL Mode", false, "", List.of("SSL Mode"),
                        List.of("disable", "allow", "prefer", "require", "verify-ca", "verify-full")),
                new DbConPropDef(TrustServerCertificate, null, "Trust Server Certificate", false, "",
                        List.of("Trust Server Certificate"), List.of("True", "False"))));
    }

    //  ● Properties
    /** Returns the PostgreSQL server type. */
    @Override
    public DbServerType serverType() {
        return DbServerType.PostgreSql;
    }

    //  ● JDBC output
    /** Uses the short database form when the caller omits the host. */
    @Override
    protected String jdbcUrl(DbConProps props) {
        if (props.find(TrustServerCertificate) != null) {
            throw new IllegalArgumentException("pgJDBC requires an explicit SSL Mode instead of TrustServerCertificate.");
        }
        String host = endpoint(props);
        return "jdbc:postgresql:" + (host.isEmpty() ? "" : "//" + host + "/") + encodedDatabase(props);
    }
}
