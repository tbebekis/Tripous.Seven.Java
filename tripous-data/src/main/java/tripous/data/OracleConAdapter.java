/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.data;

import java.util.List;
import java.util.regex.Pattern;

import static tripous.data.DbConPropType.*;

/** Maps Tripous connection options to JDBC settings for Oracle. */
public final class OracleConAdapter extends DbConAdapter {
    private static final Pattern EASY_CONNECT = Pattern.compile(
            "^(?://)?(\\[[^\\]]+\\]|[\\w.-]+)(?::([0-9]+))?/([\\w.$-]+)$", Pattern.UNICODE_CHARACTER_CLASS);

    //  ● Native sources
    /** Recognizes an unexpanded native Data Source by its original keyword. */
    private static boolean isOpaque(DbConProp prop) {
        return prop != null && prop.keyword() != null && !Database.name().equalsIgnoreCase(prop.keyword());
    }

    //  ● Construction
    /** Registers Oracle host, service, descriptor and authentication keys. */
    public OracleConAdapter() {
        super(List.of(
                new DbConPropDef(Server, null, "Server", false, "", List.of("Host"), List.of()),
                new DbConPropDef(Port, null, "Port", false, "1521", List.of(), List.of()),
                new DbConPropDef(Database, null, "Service Name / Data Source", true, "",
                        List.of("Data Source", "DataSource"), List.of()),
                new DbConPropDef(UserId, "user", "User Id", true, "", List.of("UID", "User Id", "Username"), List.of()),
                new DbConPropDef(Password, "password", "Password", false, "", List.of("Pwd"), List.of()),
                new DbConPropDef(IntegratedSecurity, null, "Integrated Security", false, "",
                        List.of("Integrated Security", "Trusted_Connection"), List.of("True", "False"))));
    }

    //  ● Properties
    /** Returns the Oracle server type. */
    @Override
    public DbServerType serverType() {
        return DbServerType.Oracle;
    }

    //  ● Parsing
    /** Expands simple Easy Connect addresses and preserves TNS aliases and descriptors. */
    @Override
    protected void readOption(DbConProps props, DbConPropType type, String key, String value) {
        if (type == Database) {
            boolean opaque = !Database.name().equalsIgnoreCase(key);
            if (opaque) {
                var match = EASY_CONNECT.matcher(value);
                if (match.matches()) {
                    merge(props, Server, key, match.group(1));
                    if (match.group(2) != null) {
                        merge(props, Port, key, match.group(2));
                    }
                    key = Database.name();
                    value = match.group(3);
                    opaque = false;
                }
            }
            DbConProp existing = props.find(Database);
            if (existing != null && isOpaque(existing) != opaque) {
                throw new IllegalArgumentException("Cannot verify Database against an opaque Oracle Data Source.");
            }
        }
        super.readOption(props, type, key, value);
    }

    //  ● Tripous output
    /** Accepts a host and service or a complete Oracle source in the server argument. */
    @Override
    protected DbConProps createProperties(String server, String database, String userName, String password) {
        if (server == null || server.isBlank()) {
            return super.createProperties(null, database, userName, password);
        }
        String source = server;
        if (database != null && !database.isBlank()) {
            source = server + "/" + database;
            if (!EASY_CONNECT.matcher(source).matches()) {
                return super.createProperties(server, database, userName, password);
            }
        }
        var props = super.createProperties(null, source, userName, password);
        props.get(Database).setKeyword("Data Source");
        return props;
    }
    /** Retains the distinction between an opaque source and a service name on the next parse. */
    @Override
    protected String outputKey(DbConProp prop) {
        return prop.propType() == Database && isOpaque(prop) ? "Data Source" : super.outputKey(prop);
    }

    //  ● JDBC output
    /** Builds a Thin URL and rejects unverifiable overlaps with a native source. */
    @Override
    protected String jdbcUrl(DbConProps props) {
        if (props.find(IntegratedSecurity) != null) {
            throw new IllegalArgumentException("Oracle Thin has no direct mapping for IntegratedSecurity.");
        }
        String prefix = "jdbc:oracle:thin:@";
        String service = props.hasProp(Database) ? props.getValue(Database) : "";
        if (props.find(Server) == null && props.find(Port) == null) {
            return prefix + service;
        }
        if (isOpaque(props.find(Database)) || service.startsWith("(")) {
            throw new IllegalArgumentException("Cannot verify Server or Port against an opaque Oracle Data Source.");
        }
        if (!props.hasProp(Server) || service.isBlank()) {
            throw new IllegalArgumentException("Oracle requires Server and Database to compose a Data Source.");
        }
        return prefix + "//" + endpoint(props) + "/" + service;
    }
}
