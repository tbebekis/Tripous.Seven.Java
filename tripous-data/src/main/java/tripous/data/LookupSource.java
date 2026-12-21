/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.data;

import tripous.TypeStore;

import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Lazily loads a mutable list for one lookup definition. Confine each source
 * and its returned list to the operation or view that owns them.
 */
public class LookupSource {
    private LookupDef lookupDef;
    private SqlStore store;
    private String storeConnection;
    /** The live choices, initially null until loaded or explicitly cleared. */
    protected List<LookupItem> list;

    //  ● Private methods
    /** Finds the optional explicit Tripous enum code. */
    private static Method valueMethod(Class<?> type) {
        try {
            var method = type.getMethod("value");
            return method.getReturnType() == int.class && !Modifier.isStatic(method.getModifiers()) ? method : null;
        } catch (NoSuchMethodException ignored) {
            return null;
        }
    }
    /** Returns the explicit code when present, preserving failures of a declared accessor. */
    private static int enumCode(Enum<?> constant, Method method) {
        if (method == null) {
            return constant.ordinal();
        }
        try {
            if (!method.canAccess(constant) && !method.trySetAccessible()) {
                throw new IllegalStateException("Cannot access value() on " + constant.getDeclaringClass().getName());
            }
            return (int) method.invoke(constant);
        } catch (ReflectiveOperationException ex) {
            throw new IllegalStateException("Cannot read enum value for " + constant.name(), ex);
        }
    }
    /** Prepares a replacement without discarding the previous list on conversion failure. */
    private List<LookupItem> newItems() {
        var items = new ArrayList<LookupItem>();
        if (lookupDef().useNullItem()) {
            items.add(new LookupItem(null, "", true));
        }
        return items;
    }
    /** Accepts ordinary and qualified identifiers. Custom queries belong in sqlText. */
    private void selectTable(String table) throws SQLException {
        for (String part : table.split("\\.", -1)) {
            DataTableDef.validateIdentifier(part);
        }
        select("select * from " + table);
    }
    /** Loads enum names in declaration order with their numeric values. */
    private void loadEnum(Class<?> type) {
        var method = valueMethod(type);
        var items = newItems();
        for (var member : type.getEnumConstants()) {
            var constant = (Enum<?>) member;
            items.add(new LookupItem(enumCode(constant, method), constant.name()));
        }
        clearList();
        list.addAll(items);
    }

    //  ● Construction
    /** Creates a source without opening a connection. */
    public LookupSource() {
    }
    /** Associates the first supplied definition with this instance. */
    public void initialize(LookupDef definition) {
        Objects.requireNonNull(definition, "definition");
        if (lookupDef == null) {
            lookupDef = definition;
        }
    }

    //  ● Properties
    /** Returns the definition after initialization. */
    public LookupDef lookupDef() {
        if (lookupDef == null) {
            throw new IllegalStateException("Initialize the lookup source before use.");
        }
        return lookupDef;
    }
    /** Resolves the store only when a database operation needs it. */
    protected SqlStore store() {
        String connection = lookupDef().connectionName();
        if (store == null || !connection.equals(storeConnection)) {
            store = connection.isBlank() ? SqlStores.createDefaultSqlStore() : SqlStores.createSqlStore(connection);
            storeConnection = connection;
        }
        return store;
    }

    //  ● Choices
    /** Loads once and returns the live list, including when empty. */
    public List<LookupItem> getList() throws SQLException {
        if (list == null) {
            reload();
        }
        return list;
    }
    /** Re-reads the definition's source and updates the existing list in place. */
    public void reload() throws SQLException {
        var def = lookupDef();
        String table = def.tableName();
        if (table != null && !table.isBlank()) {
            selectTable(table);
        } else if (def.sqlText() != null && !def.sqlText().isBlank()) {
            select(def.sqlText());
        } else if (def.enumTypeName() != null && !def.enumTypeName().isBlank()) {
            var type = TypeStore.get(def.enumTypeName());
            if (!type.isEnum()) {
                throw new IllegalStateException("Invalid lookup enum: " + type.getName());
            }
            loadEnum(type);
        } else if (!def.connectionName().isBlank() && store().tableExists(def.name())) {
            selectTable(def.name());
        } else {
            clearList();
        }
    }
    /** Empties the live list without scheduling a reload. */
    public void clearList() {
        if (list == null) {
            list = new ArrayList<>();
        } else {
            list.clear();
        }
    }
    /** Finds the first matching value by equality or text, returning null when absent. */
    public LookupItem findItem(Object value) throws SQLException {
        for (var item : getList()) {
            if (value == null) {
                if (item.isNullItem() || item.value() == null) {
                    return item;
                }
            } else if (item.value() != null && (value.equals(item.value())
                    || value.toString().equals(item.value().toString()))) {
                return item;
            }
        }
        return null;
    }

    //  ● Loading
    /** Executes a trusted query or clears the list when the query is blank. */
    public void select(String sqlText) throws SQLException {
        if (sqlText == null || sqlText.isBlank()) {
            clearList();
        } else {
            loadFrom(store().select(sqlText));
        }
    }
    /** Retains the source rows so callers can inspect additional columns. */
    public void loadFrom(DataTable tbl) {
        Objects.requireNonNull(tbl, "tbl");
        var def = lookupDef();
        var colValue = tbl.findColumn(def.valueField());
        var colDisplay = tbl.findColumn(def.displayField());
        if (colValue == null || colDisplay == null) {
            String missing = colValue == null ? def.valueField() : def.displayField();
            throw new IllegalStateException("Lookup '" + def.name() + "' has no column '" + missing + "'.");
        }
        var items = newItems();
        for (var row : tbl.rows()) {
            items.add(new LookupItem(row.get(colValue), Objects.toString(row.get(colDisplay), ""), row));
        }
        clearList();
        list.addAll(items);
    }
    /** Loads all constants of the supplied member's declaring enum. */
    public void loadFrom(Enum<?> value) {
        loadFrom(Objects.requireNonNull(value, "value").getDeclaringClass());
    }
    /** Loads all constants using public int value() when present, otherwise ordinal(). */
    public void loadFrom(Class<? extends Enum<?>> type) {
        Objects.requireNonNull(type, "type");
        if (!type.isEnum()) {
            throw new IllegalArgumentException("Expected an enum type.");
        }
        loadEnum(type);
    }
}
