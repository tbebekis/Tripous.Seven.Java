/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.data;

import org.junit.jupiter.api.AfterEach;

import java.nio.file.Path;
import java.sql.SQLException;
import java.util.Locale;
import java.util.UUID;

import static org.junit.jupiter.api.Assumptions.assumeTrue;

/** Creates private system language and resource tables for each integration scenario. */
abstract class ResourceTestFixture {
    /** Runs while both system tables exist. */
    @FunctionalInterface
    interface Scenario {
        /** Exercises the prepared language and resource tables. */
        void run() throws Exception;
    }

    private final String previousLang = DbConfig.sysLangTableName();
    private final String previousRes = DbConfig.sysStrResTableName();
    final String prefix = "TPR" + UUID.randomUUID().toString().substring(0, 8).toUpperCase(Locale.ROOT);
    final String lang = prefix + "L";
    final String res = prefix + "R";
    final DbConnectionInfo info = new DbConnectionInfo();
    SqlStore store;

    //  ● Fixture
    /** Restores the table names even if a fixture fails during initialization. */
    @AfterEach
    void restore() {
        DbConfig.setSysLangTableName(previousLang);
        DbConfig.setSysStrResTableName(previousRes);
    }
    /** Selects a dedicated database and allocates independent system table names. */
    void connect(DbServerType type, Path directory) {
        info.setName(prefix);
        info.setDbServerType(type);
        if (type == DbServerType.Sqlite) {
            info.setConnectionString("Database=" + directory.resolve("localization.db") + ";busy_timeout=500;foreign_keys=true");
        } else {
            String key = "TRIPOUS_TEST_" + type.name().toUpperCase(Locale.ROOT) + "_MODULE_CONNECTION_STRING";
            String source = System.getenv(key);
            assumeTrue(source != null && !source.isBlank(), key + " is not configured.");
            info.setConnectionString(source);
        }
        store = new SqlStore(info);
        DbConfig.setSysLangTableName(lang);
        DbConfig.setSysStrResTableName(res);
    }
    /** Removes a successfully created table without retaining Oracle recycle bin objects. */
    private void drop(String table) throws SQLException {
        store.execSql("drop table " + table + (info.dbServerType() == DbServerType.Oracle ? " purge" : ""));
    }
    /** Creates translations using the system schema and real parameter bindings. */
    void add(String language, String key, String value) throws SQLException {
        store.execSql("insert into " + res + " (Id, LanguageId, ResKey, ResValue) values (:Id, :Lang, :K, :V)",
                new SqlParams().add("Id", UUID.randomUUID().toString()).add("Lang", language)
                        .add("K", key).add("V", value));
    }
    /** Creates the language set and drops only successfully created tables in reverse order. */
    void withResources(DbServerType type, Path directory, Scenario scenario) throws Exception {
        connect(type, directory);
        store.createTable(SystemSchemaVersion1.createLanguageTable().getDefText());
        try {
            store.createTable(SystemSchemaVersion1.createResourcesTable(lang).getDefText());
            try {
                String sql = "insert into " + lang + " (Id, Code, Name, CultureName, IsDefault, IsActive) values ";
                store.execSql(sql + "('E','en','English','en-US',0,2)");
                store.execSql(sql + "('G','el','Greek',null,0,-1)");
                store.execSql(sql + "('C','cy','Cyprus','el-CY',0,1)");
                store.execSql(sql + "('D','de','German','de-DE',-1,2)");
                store.execSql(sql + "('X','xx','Disabled','xx-XX',1,0)");
                scenario.run();
            } finally {
                drop(res);
            }
        } finally {
            drop(lang);
        }
    }
}
