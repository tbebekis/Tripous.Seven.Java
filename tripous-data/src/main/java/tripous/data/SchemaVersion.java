/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.data;

import tripous.JsonProperty;

import java.util.ArrayList;
import java.util.List;

/**
 * Describes one schema upgrade. Tables, views and statements retain their declaration order
 * within each list. The provider expands portable SQL tokens at execution time.
 */
public class SchemaVersion {
    private Class<? extends SchemaVersionDef> definitionType;
    private int version;
    private final List<SchemaItem> tables = new ArrayList<>();
    private final List<SchemaItem> views = new ArrayList<>();
    private final List<String> statementsBefore = new ArrayList<>();
    private final List<String> statements = new ArrayList<>();
    private final List<String> statementsAfter = new ArrayList<>();

    //  ● Private methods
    /** Validates each table or view in registration order. */
    private static void checkItems(List<SchemaItem> items) {
        for (var item : items) {
            if (item == null) {
                throw new IllegalStateException("A schema item cannot be null.");
            }
            item.checkDescriptor();
        }
    }
    /** Stores only the lookup name and the generated neutral CREATE TABLE statement. */
    private void addLookupTable(String tableName, boolean withCode, boolean withIsActive, DataFieldType keyType) {
        var table = DataTableDef.createLookup(tableName, withCode, withIsActive, keyType);
        var item = new SchemaItem();
        item.setName(table.name());
        item.setSqlText(table.getDefText());
        tables.add(item);
    }

    //  ● Construction
    /** Creates an unnumbered version with empty lists. */
    public SchemaVersion() {
    }

    //  ● Registration
    /** Returns the registering definition class or null for a directly populated version. */
    Class<? extends SchemaVersionDef> definitionType() {
        return definitionType;
    }
    /** Records the definition class for duplicate registration checks. */
    void setDefinitionType(Class<? extends SchemaVersionDef> value) {
        definitionType = value;
    }

    //  ● Validation
    /** Requires a positive version number and valid table and view descriptors. */
    public void checkDescriptor() {
        if (version <= 0) {
            throw new IllegalStateException("A schema version number must be positive.");
        }
        checkItems(tables);
        checkItems(views);
    }

    //  ● Lookup tables
    /** Registers an Id and Name lookup using the current default key type. */
    public void addLookup(String tableName) {
        addLookup(tableName, null);
    }
    /** Registers an Id and Name lookup with an optional key type. */
    public void addLookup(String tableName, DataFieldType keyType) {
        addLookupTable(tableName, false, false, keyType);
    }
    /** Registers an Id, Code and Name lookup using the current default key type. */
    public void addLookupWithCode(String tableName) {
        addLookupWithCode(tableName, null);
    }
    /** Registers an Id, Code and Name lookup with an optional key type. */
    public void addLookupWithCode(String tableName, DataFieldType keyType) {
        addLookupTable(tableName, true, false, keyType);
    }
    /** Registers an Id, Code, Name and IsActive lookup using the current default key type. */
    public void addLookupWithCodeAndIsActive(String tableName) {
        addLookupWithCodeAndIsActive(tableName, null);
    }
    /** Registers an Id, Code, Name and IsActive lookup with an optional key type. */
    public void addLookupWithCodeAndIsActive(String tableName, DataFieldType keyType) {
        addLookupTable(tableName, true, true, keyType);
    }

    //  ● Properties
    /** Returns the schema version number. */
    public int version() {
        return version;
    }
    /** Sets the schema version number. */
    public void setVersion(int value) {
        version = value;
    }
    /** Returns the mutable list of tables to create. */
    @JsonProperty
    public List<SchemaItem> tables() {
        return tables;
    }
    /** Returns the mutable list of views to create after the tables. */
    @JsonProperty
    public List<SchemaItem> views() {
        return views;
    }
    /** Returns the mutable list of statements to run before creating tables and views. */
    @JsonProperty
    public List<String> statementsBefore() {
        return statementsBefore;
    }
    /** Returns the mutable list of statements to run after views and before the first commit. */
    @JsonProperty
    public List<String> statements() {
        return statements;
    }
    /** Returns the mutable list of statements to run after the first commit and before recording the version. */
    @JsonProperty
    public List<String> statementsAfter() {
        return statementsAfter;
    }
}
