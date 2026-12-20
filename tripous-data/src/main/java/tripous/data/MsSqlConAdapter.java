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

/** Maps Tripous connection options to JDBC settings for MsSql. */
public final class MsSqlConAdapter extends DbConAdapter {
    //  ● Construction
    /** Registers SQL Server aliases and Microsoft JDBC properties. */
    public MsSqlConAdapter() {
        super(List.of(
                new DbConPropDef(Server, null, "Server", true, "",
                        List.of("Data Source", "DataSource", "Address", "Addr", "Network Address"), List.of()),
                new DbConPropDef(Port, null, "Port", false, "1433", List.of(), List.of()),
                new DbConPropDef(Database, "databaseName", "Database", true, "", List.of("Initial Catalog"), List.of()),
                new DbConPropDef(UserId, "user", "User Id", false, "", List.of("UID", "User Id", "Username"), List.of()),
                new DbConPropDef(Password, "password", "Password", false, "", List.of("Pwd"), List.of()),
                new DbConPropDef(IntegratedSecurity, "integratedSecurity", "Integrated Security", false, "",
                        List.of("Integrated Security", "Trusted_Connection"), List.of("True", "False")),
                new DbConPropDef(TrustServerCertificate, "trustServerCertificate", "Trust Server Certificate",
                        false, "", List.of("Trust Server Certificate"), List.of("True", "False"))));
    }

    //  ● Properties
    /** Returns the SQL Server type. */
    @Override
    public DbServerType serverType() {
        return DbServerType.MsSql;
    }

    //  ● Parsing
    /** Splits the trailing decimal port of a native SQL Server address. */
    @Override
    protected void readOption(DbConProps props, DbConPropType type, String key, String value) {
        if (type == Server) {
            int comma = value.lastIndexOf(',');
            if (comma > 0 && value.substring(comma + 1).matches("[0-9]+")) {
                merge(props, Port, key, value.substring(comma + 1));
                value = value.substring(0, comma);
            }
            if (value.regionMatches(true, 0, "tcp:", 0, 4)) {
                value = value.substring(4);
            }
        }
        super.readOption(props, type, key, value);
    }

    //  ● JDBC output
    /** Leaves the database name in the driver properties to preserve delimiters. */
    @Override
    protected String jdbcUrl(DbConProps props) {
        return "jdbc:sqlserver://" + endpoint(props);
    }
}
