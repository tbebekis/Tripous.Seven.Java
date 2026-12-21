/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.data;

import tripous.AppUser;
import tripous.UserContext;
import tripous.UserLevel;

import java.sql.SQLException;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/** Exercises Config against each provider's freshly installed system schema. */
final class ConfigIntegration {
    //  ● Private methods
    /** Inserts a real audit identity for the session. */
    private static UserContext user(SqlStore store, String id, UserLevel level) throws SQLException {
        store.execSql("INSERT INTO SYS_APP_USER (Id, UserName, Password, Salt, FullName, UserLevelId)"
                + " VALUES (:id, :id, 'fixture', 'fixture', :id, :level)",
                new SqlParams().add("id", id).add("level", level.value()));
        var user = AppUser.builder().id(id).userLevel(EnumSet.of(level)).build();
        return new UserContext(user, SystemSchema.DEFAULT_COMPANY_ID);
    }
    /** Validates inheritance, clearing, audit information and failed writes. */
    private static void verifyScopes(SqlStore store, ConfigPropertyDef def) throws SQLException {
        var admin = user(store, "cfgAdmin", UserLevel.Admin);
        var user = user(store, "cfgUser", UserLevel.User);
        String name = def.name();
        def.setDefaultValue("default");
        assertEquals("default", Config.getValue(name, user, store));
        assertNull(Config.getValue(name, ConfigScope.User, user, store));
        assertThrows(SecurityException.class, () -> Config.setValue(name, "x", ConfigScope.System, user, store));
        assertThrows(NoSuchElementException.class, () -> Config.setValue(name, "x", ConfigScope.Company,
                new UserContext(admin.currentUser(), "missing"), store));
        Config.setApplicationValue(name, "system", store);
        Config.setValue(name, "company", ConfigScope.Company, admin, store);
        Config.setValue(name, "personal", ConfigScope.User, user, store);
        assertEquals("system", Config.getValue(name, null, store));
        assertEquals("company", Config.getValue(name, admin, store));
        assertEquals("personal", Config.getValue(name, user, store));
        assertEquals("company", Config.getValue(name, ConfigScope.Company, user, store));
        var applied = new ArrayList<String>();
        def.setApplyValueFunc((property, value) -> applied.add(value));
        Config.setValue(name, "", ConfigScope.User, user, store);
        assertNull(Config.getValue(name, ConfigScope.User, user, store));
        assertEquals("company", Config.getValue(name, user, store));
        assertEquals("cfgUser", store.stringResult("SELECT ModifiedBy FROM SYS_CONFIG WHERE OwnerKey = 'cfgUser'"
                + " AND ScopeId = 2 AND ConfigValue IS NULL AND TextValue IS NULL AND ModifiedAt IS NOT NULL"));
        var missing = AppUser.builder().id("missing").userLevel(EnumSet.of(UserLevel.Admin)).build();
        assertThrows(SQLException.class, () -> Config.setValue(name, "rejected", ConfigScope.System,
                new UserContext(missing), store));
        assertEquals(1, applied.size());
        assertNull(applied.getFirst());
        assertEquals("system", Config.getValue(name, null, store));
        def.setApplyValueFunc(null);
    }
    /** Checks long text and JSON retrieval, then switches the same row back to scalar storage. */
    private static void verifyText(SqlStore store, ConfigPropertyDef def) throws SQLException {
        String name = def.name();
        def.setKind(ConfigValueKind.Memo);
        String memo = "Ελληνικό κείμενο\n".repeat(1024);
        Config.setApplicationValue(name, memo, store);
        assertEquals(memo, Config.getValue(name, null, store));
        def.setKind(ConfigValueKind.Object);
        Config.setApplicationValue(name, "{\"Count\":3}", store);
        assertEquals(3, Config.getObjectValue(name, Map.class, null, store).get("Count"));
        var params = new SqlParams().add("name", name);
        String system = " FROM SYS_CONFIG WHERE Name = :name AND ScopeId = 0 AND OwnerKey = 'SYSTEM'";
        assertEquals(1, store.integerResult("SELECT COUNT(*)" + system
                + " AND ConfigValue IS NULL AND TextValue IS NOT NULL", -1, params));
        def.setKind(ConfigValueKind.String);
        Config.setApplicationValue(name, "final", store);
        assertEquals("final", store.stringResult("SELECT ConfigValue" + system
                + " AND TextValue IS NULL AND ModifiedBy IS NULL", null, params));
    }

    //  ● Construction
    /** Prevents construction of this test helper. */
    private ConfigIntegration() {
    }

    //  ● Integration
    /** Uses only the supplied disposable store and releases its temporary definition. */
    static void verify(SqlStore store) throws SQLException {
        var def = DataRegistry.addConfigProperty("Integration." + UUID.randomUUID());
        try {
            verifyScopes(store, def);
            verifyText(store, def);
        } finally {
            DataRegistry.configProperties().remove(def);
        }
    }
}
