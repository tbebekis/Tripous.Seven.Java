/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.tests;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tripous.AppUser;
import tripous.TypeStore;
import tripous.UserContext;
import tripous.UserLevel;
import tripous.data.*;

import java.nio.file.Path;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.NoSuchElementException;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/** Exercises scoped settings on an isolated SQLite installation with foreign keys enabled. */
public class ConfigTest {
    private final String name = "Test." + UUID.randomUUID();
    private final String previous = DbConfig.defaultConnectionName();
    private final UserContext user = context("user", UserLevel.User);
    private final UserContext admin = context("admin", UserLevel.Admin);
    private ConfigPropertyDef property;
    private SqlStore store;

    /** An application setting resolved by an explicit type alias. */
    public static class Layout {
        private int count;

        /** Returns the number of columns. */
        public int count() {
            return count;
        }
        /** Sets the number of columns. */
        public void setCount(int value) {
            count = value;
        }
    }

    //  ● Fixtures
    /** Builds a session for the default company. */
    private static UserContext context(String id, UserLevel level) {
        return new UserContext(AppUser.builder().id(id).userLevel(EnumSet.of(level)).build(),
                SystemSchema.DEFAULT_COMPANY_ID);
    }
    /** Installs the actual system schema and supplies two audit identities. */
    @BeforeEach
    void install(@TempDir Path folder) throws SQLException {
        var info = new DbConnectionInfo();
        info.setName(name);
        info.setConnectionString("Database=" + folder.resolve("config.db") + ";foreign_keys=true");
        Db.connections().add(info);
        DbConfig.setDefaultConnectionName(name);
        SystemSchema.register(name).execute();
        store = new SqlStore(info);
        store.execSql("""
                INSERT INTO SYS_APP_USER (Id, UserName, Password, Salt, FullName, UserLevelId)
                VALUES ('admin', 'admin', 'fixture', 'fixture', 'Admin', 4),
                       ('user', 'user', 'fixture', 'fixture', 'User', 2)
                """);
        property = DataRegistry.addConfigProperty(name).setDefaultValue("Default");
    }
    /** Removes only this test's registrations and restores the default connection. */
    @AfterEach
    void restore() {
        DataRegistry.configProperties().remove(property);
        Schemas.list().remove(Schemas.find("System", name));
        DbConfig.setDefaultConnectionName(previous);
        Db.connections().remove(name);
    }

    //  ● Resolution
    /** Inherits values by scope and keeps an audit row when the user clears an override. */
    @Test
    void resolvesAndClearsOverrides() throws SQLException {
        assertEquals("Default", Config.getValue(name, user, store));
        assertNull(Config.getValue(name, ConfigScope.User, user));
        Config.setValue(name, "System", ConfigScope.System, admin, store);
        Config.setValue(name, "Company", ConfigScope.Company, admin);
        Config.setValue(name.toUpperCase(java.util.Locale.ROOT), "User", ConfigScope.User, user);
        assertEquals("System", Config.getValue(name));
        assertEquals("Company", Config.getValue(name, admin));
        assertEquals("User", Config.getValue(name, user));
        assertEquals("Company", Config.getValue(name, ConfigScope.Company, user, store));
        assertEquals("System", Config.getValue(name, ConfigScope.System, null));
        assertNull(Config.getValue(name, ConfigScope.Company, new UserContext(user.currentUser())));
        String id = store.stringResult("SELECT Id FROM SYS_CONFIG WHERE ScopeId = 2");
        assertEquals(UUID.fromString(id).toString().toUpperCase(java.util.Locale.ROOT), id);
        Config.setValue(name, "", ConfigScope.User, user, store);
        assertNull(Config.getValue(name, ConfigScope.User, user));
        assertEquals("Company", Config.getValue(name, user));
        assertEquals(id, store.stringResult("SELECT Id FROM SYS_CONFIG WHERE ModifiedBy = 'user' AND OwnerKey = 'user'"
                + " AND ModifiedAt IS NOT NULL AND ConfigValue IS NULL AND TextValue IS NULL"));
        Config.setValue(name, null, ConfigScope.Company, admin);
        assertEquals("System", Config.getValue(name, user));
        assertEquals(3, store.integerResult("SELECT COUNT(*) FROM SYS_CONFIG", -1));
        property.setScopes(EnumSet.of(ConfigScope.User));
        assertEquals("Default", Config.getValue(name, user));
        assertNull(Config.getValue(name, ConfigScope.System, admin));
    }
    /** Distinguishes application writes from ordinary user and administrator writes. */
    @Test
    void protectsAccess() throws SQLException {
        assertThrows(NoSuchElementException.class, () -> Config.getValue(name + ".missing"));
        assertThrows(SecurityException.class, () -> Config.setValue(name, "x", ConfigScope.User, null));
        assertThrows(SecurityException.class, () -> Config.setValue(name, "x", ConfigScope.System, user));
        assertThrows(SecurityException.class, () -> Config.setValue(name, "x", ConfigScope.Company, user));
        assertThrows(SecurityException.class, () -> Config.setValue(name, "x", ConfigScope.Company,
                new UserContext(admin.currentUser())));
        assertThrows(NoSuchElementException.class, () -> Config.setValue(name, "x", ConfigScope.Company,
                new UserContext(admin.currentUser(), "missing")));
        property.setSecurityLevel(EnumSet.of(UserLevel.Admin));
        assertThrows(SecurityException.class, () -> Config.getValue(name, user));
        assertThrows(SecurityException.class, () -> Config.getValue(name, ConfigScope.User, user));
        assertThrows(SecurityException.class, () -> Config.setValue(name, "x", ConfigScope.User, user));
        assertThrows(SecurityException.class, () -> Config.setApplicationValue(name, "x"));
        assertEquals(0, store.integerResult("SELECT COUNT(*) FROM SYS_CONFIG", -1));
        Config.setValue(name, "ok", ConfigScope.System, context("admin", UserLevel.God));
        assertEquals("ok", Config.getValue(name, admin));
        property.setSecurityLevel(EnumSet.noneOf(UserLevel.class)).setScopes(EnumSet.of(ConfigScope.User));
        assertThrows(IllegalStateException.class, () -> Config.setApplicationValue(name, "x"));
        assertThrows(IllegalStateException.class, () -> Config.setValue(name, "x", ConfigScope.System, admin));
    }

    //  ● Storage
    /** Enforces the scalar limit and clears the unused column on updates. */
    @Test
    void storesApplicationValues() throws SQLException {
        String scalar = "α".repeat(512);
        Config.setApplicationValue(name, scalar, store);
        assertThrows(IllegalArgumentException.class, () -> Config.setApplicationValue(name, scalar + "x"));
        assertEquals(scalar, store.stringResult("SELECT ConfigValue FROM SYS_CONFIG WHERE OwnerKey = 'SYSTEM'"
                + " AND ModifiedBy IS NULL AND TextValue IS NULL"));
        property.setKind(ConfigValueKind.Memo);
        String memo = "Ελληνικό κείμενο\n".repeat(4096);
        Config.setApplicationValue(name, memo);
        assertEquals(memo, Config.getValue(name, null, store));
        assertNull(store.selectResult("SELECT ConfigValue FROM SYS_CONFIG"));
        property.setKind(ConfigValueKind.String);
        Config.setApplicationValue(name, "  ");
        assertEquals("  ", Config.getValue(name));
        assertNull(store.selectResult("SELECT TextValue FROM SYS_CONFIG"));
        assertEquals(1, store.integerResult("SELECT COUNT(*) FROM SYS_CONFIG", -1));
    }
    /** Deserializes defaults and stored objects, enforcing compatibility with a declared type. */
    @Test
    void resolvesObjectTypes() throws SQLException {
        property.setKind(ConfigValueKind.Object).setDefaultValue("{\"Count\":1}");
        assertEquals(1, Config.getObjectValue(name, Layout.class).count());
        Config.setValue(name, "{\"Count\":3}", ConfigScope.User, user);
        assertEquals(3, Config.getObjectValue(name, Layout.class, user).count());
        assertEquals(1, store.integerResult("SELECT COUNT(*) FROM SYS_CONFIG WHERE TextValue IS NOT NULL"
                + " AND ConfigValue IS NULL", -1));
        TypeStore.register("ConfigTest.Layout", Layout.class);
        property.setTypeName("ConfigTest.Layout");
        var result = Config.getObjectValue(name, Object.class, user, store);
        assertEquals(3, assertInstanceOf(Layout.class, result).count());
        assertThrows(IllegalStateException.class, () -> Config.getObjectValue(name, String.class, user));
        property.setTypeName("Missing." + name);
        assertThrows(NoSuchElementException.class, () -> Config.getObjectValue(name, Layout.class, user));
        property.setDefaultValue(" ");
        assertNull(Config.getObjectValue(name, Layout.class));
    }
    /** Reads committed values on another connection and checks both sides of callback failure. */
    @Test
    void appliesOnlyAfterCommit() throws SQLException {
        var values = new ArrayList<String>();
        property.setApplyValueFunc((definition, value) -> {
            assertSame(property, definition);
            try {
                assertEquals(value, Config.getValue(name, ConfigScope.System, null, store));
            } catch (SQLException ex) {
                fail(ex);
            }
            values.add(value);
        });
        Config.setApplicationValue(name, "saved");
        Config.setApplicationValue(name, "");
        assertEquals(2, values.size());
        assertEquals("saved", values.getFirst());
        assertNull(values.getLast());
        assertThrows(SQLException.class, () -> Config.setValue(name, "rejected", ConfigScope.System,
                context("missing", UserLevel.Admin)));
        assertEquals(2, values.size());
        assertEquals("Default", Config.getValue(name));
        var error = new IllegalStateException("Callback failed");
        property.setApplyValueFunc((definition, value) -> { throw error; });
        assertSame(error, assertThrows(IllegalStateException.class, () -> Config.setApplicationValue(name, "done")));
        assertEquals("done", Config.getValue(name));
    }
}
