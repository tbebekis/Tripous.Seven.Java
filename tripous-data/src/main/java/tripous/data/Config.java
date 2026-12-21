/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.data;

import tripous.Json;
import tripous.TypeStore;
import tripous.UserContext;

import java.sql.SQLException;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Locale;
import java.util.NoSuchElementException;
import java.util.UUID;

/** Reads and writes registered application settings by user, company and system. */
public final class Config {
    /** Owner of system-wide values. */
    public static final String SYSTEM_OWNER_KEY = "SYSTEM";
    /** Property controlling the DataForm FactBox pane. */
    public static final String SHOW_DATA_FORM_FACT_BOX_PANE = "ShowDataFormFactBoxPane";

    private static final List<ConfigScope> precedence = List.of(ConfigScope.User, ConfigScope.Company, ConfigScope.System);
    private static final String where = "ScopeId = :ScopeId AND OwnerKey = :OwnerKey AND Name = :Name";

    //  ● Definitions and owners
    /** Validates the definition and checks access before consulting storage. */
    private static ConfigPropertyDef getDefinition(String name, UserContext context) {
        var definition = DataRegistry.configProperties().get(name);
        definition.checkDescriptor();
        if (!definition.canAccess(context)) {
            throw new SecurityException("Access denied to configuration property '" + name + "'.");
        }
        return definition;
    }
    /** Resolves the owner independently of the user modifying the value. */
    private static String ownerKey(ConfigScope scope, UserContext context) {
        return switch (scope) {
            case System -> SYSTEM_OWNER_KEY;
            case Company -> context == null ? null : context.companyId();
            case User -> context == null || context.currentUser() == null ? null : context.currentUser().id();
        };
    }
    /** Identifies values stored in the long text column. */
    private static boolean isLongText(ConfigPropertyDef definition) {
        return definition.kind() == ConfigValueKind.Memo || definition.kind() == ConfigValueKind.Object;
    }

    //  ● Storage
    /** Uses the supplied store or resolves the current default connection. */
    private static SqlStore resolveStore(SqlStore store) {
        return store == null ? SqlStores.createDefaultSqlStore() : store;
    }
    /** Uses the registered spelling of the name even on case-sensitive databases. */
    private static SqlParams createParams(ConfigPropertyDef definition, ConfigScope scope, String owner) {
        return new SqlParams().add("ScopeId", scope.value()).add("OwnerKey", owner).add("Name", definition.name());
    }
    /** Reads one stored value without applying inheritance or defaults. */
    private static String selectValue(SqlStore store, ConfigPropertyDef definition, ConfigScope scope, String owner)
            throws SQLException {
        String table = DbConfig.sysConfigTableName();
        DataTableDef.validateIdentifier(table);
        String field = isLongText(definition) ? "TextValue" : "ConfigValue";
        return store.stringResult("SELECT " + field + " FROM " + table + " WHERE " + where,
                null, createParams(definition, scope, owner));
    }
    /** Skips unavailable scopes and resolves the default store only when a query is necessary. */
    private static String resolveValue(ConfigPropertyDef definition, UserContext context, SqlStore store)
            throws SQLException {
        for (var scope : precedence) {
            String owner = ownerKey(scope, context);
            if (!definition.supportsScope(scope) || owner == null || owner.isBlank()) {
                continue;
            }
            store = resolveStore(store);
            String value = selectValue(store, definition, scope, owner);
            if (value != null && !value.isEmpty()) {
                return value;
            }
        }
        return definition.defaultValue();
    }
    /** Saves the value and audit fields in one transaction. The callback runs after commit. */
    private static void saveValue(ConfigPropertyDef definition, String value, ConfigScope scope, String owner,
                                  String userId, SqlStore store) throws SQLException {
        String table = DbConfig.sysConfigTableName();
        String companyTable = DbConfig.sysCompanyTableName();
        DataTableDef.validateIdentifier(table);
        DataTableDef.validateIdentifier(companyTable);
        boolean longText = isLongText(definition);
        if (!longText && value != null && value.length() > 512) {
            throw new IllegalArgumentException("A scalar configuration value cannot exceed 512 characters.");
        }
        String stored = value == null || value.isEmpty() ? null : value;
        var db = resolveStore(store);
        db.execSql(transaction -> {
            if (scope == ConfigScope.Company && db.selectResult(transaction,
                    "SELECT Id FROM " + companyTable + " WHERE Id = :Id", null,
                    new SqlParams().add("Id", owner)) == null) {
                throw new NoSuchElementException("Company '" + owner + "' was not found.");
            }
            var params = createParams(definition, scope, owner);
            Object id = db.selectResult(transaction, "SELECT Id FROM " + table + " WHERE " + where, null, params);
            params.add("ConfigValue", longText ? null : stored).add("TextValue", longText ? stored : null)
                    .add("ModifiedAt", LocalDateTime.now(ZoneOffset.UTC)).add("ModifiedBy", userId);
            if (id == null) {
                params.add("Id", UUID.randomUUID().toString().toUpperCase(Locale.ROOT));
                db.execSql(transaction, "INSERT INTO " + table
                        + " (Id, ScopeId, OwnerKey, Name, ConfigValue, TextValue, ModifiedAt, ModifiedBy)"
                        + " VALUES (:Id, :ScopeId, :OwnerKey, :Name, :ConfigValue, :TextValue, :ModifiedAt, :ModifiedBy)",
                        params);
            } else {
                db.execSql(transaction, "UPDATE " + table
                        + " SET ConfigValue = :ConfigValue, TextValue = :TextValue,"
                        + " ModifiedAt = :ModifiedAt, ModifiedBy = :ModifiedBy WHERE " + where, params);
            }
        });
        var apply = definition.applyValueFunc();
        if (apply != null) {
            apply.accept(definition, stored);
        }
    }

    //  ● Construction
    /** Prevents construction of this utility class. */
    private Config() {
    }

    //  ● Reading
    /** Resolves an application setting without a user context. */
    public static String getValue(String name) throws SQLException {
        return getValue(name, (UserContext) null, null);
    }
    /** Resolves the effective value on the default connection. */
    public static String getValue(String name, UserContext context) throws SQLException {
        return getValue(name, context, null);
    }
    /** Tries user, company and system values in order, then the descriptor default. */
    public static String getValue(String name, UserContext context, SqlStore store) throws SQLException {
        return resolveValue(getDefinition(name, context), context, store);
    }
    /** Reads only the requested scope on the default connection. */
    public static String getValue(String name, ConfigScope scope, UserContext context) throws SQLException {
        return getValue(name, scope, context, null);
    }
    /** Returns null for a missing or inapplicable scope, without falling back to other values. */
    public static String getValue(String name, ConfigScope scope, UserContext context, SqlStore store)
            throws SQLException {
        var definition = getDefinition(name, context);
        String owner = ownerKey(scope, context);
        if (!definition.supportsScope(scope) || owner == null || owner.isBlank()) {
            return null;
        }
        return selectValue(resolveStore(store), definition, scope, owner);
    }

    //  ● Object values
    /** Deserializes an application setting without a user context. */
    public static <T> T getObjectValue(String name, Class<T> type) throws SQLException {
        return getObjectValue(name, type, null, null);
    }
    /** Deserializes the effective value on the default connection. */
    public static <T> T getObjectValue(String name, Class<T> type, UserContext context) throws SQLException {
        return getObjectValue(name, type, context, null);
    }
    /** Resolves an optional registered type and checks compatibility before reading JSON. */
    public static <T> T getObjectValue(String name, Class<T> type, UserContext context, SqlStore store)
            throws SQLException {
        var definition = getDefinition(name, context);
        String value = resolveValue(definition, context, store);
        if (value == null || value.isBlank()) {
            return null;
        }
        String typeName = definition.typeName();
        Class<?> actual = typeName == null || typeName.isBlank() ? type : TypeStore.get(typeName);
        if (!type.isAssignableFrom(actual)) {
            throw new IllegalStateException("Configuration property '" + name + "' is not assignable to " + type.getName());
        }
        return Json.deserialize(value, actual.asSubclass(type));
    }

    //  ● Writing
    /** Writes a scoped setting on the default connection. */
    public static void setValue(String name, String value, ConfigScope scope, UserContext context) throws SQLException {
        setValue(name, value, scope, context, null);
    }
    /** Writes an identified user's setting. Company and system changes require Admin or God. */
    public static void setValue(String name, String value, ConfigScope scope, UserContext context, SqlStore store)
            throws SQLException {
        var definition = getDefinition(name, context);
        if (!definition.supportsScope(scope)) {
            throw new IllegalStateException("Configuration property '" + name + "' does not support " + scope + ".");
        }
        String owner = ownerKey(scope, context);
        var user = context == null ? null : context.currentUser();
        if (owner == null || owner.isBlank() || user == null || user.id() == null || user.id().isBlank()) {
            throw new SecurityException("An identified user and scope owner are required.");
        }
        if (scope != ConfigScope.User && !user.isAdmin() && !user.isGod()) {
            throw new SecurityException("Administrator access is required for company and system settings.");
        }
        saveValue(definition, value, scope, owner, user.id(), store);
    }
    /** Writes an application setting on the default connection without an acting user. */
    public static void setApplicationValue(String name, String value) throws SQLException {
        setApplicationValue(name, value, null);
    }
    /** Writes a system setting only when the descriptor allows access without a user. */
    public static void setApplicationValue(String name, String value, SqlStore store) throws SQLException {
        var definition = getDefinition(name, null);
        if (!definition.supportsScope(ConfigScope.System)) {
            throw new IllegalStateException("Configuration property '" + name + "' does not support system scope.");
        }
        saveValue(definition, value, ConfigScope.System, SYSTEM_OWNER_KEY, null, store);
    }
}
