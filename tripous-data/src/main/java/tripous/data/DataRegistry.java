/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.data;

import tripous.DefList;
import tripous.UserContext;
import tripous.UserLevel;

import java.sql.SQLException;
import java.util.EnumSet;

/** Application-wide registry of declarative data definitions. */
public final class DataRegistry {
    private static final DefList<SelectViewDef> selectViews = new DefList<>(SelectViewDef.class);
    private static final DefList<ModuleDef> modules = new DefList<>(ModuleDef.class);
    private static final DefList<ConfigPropertyDef> configProperties = new DefList<>(ConfigPropertyDef.class);
    private static final DefList<CodeProviderDef> codeProviders = new DefList<>(CodeProviderDef.class);
    private static final DefList<LookupDef> lookups = new DefList<>(LookupDef.class);
    private static final DefList<LocatorDef> locators = new DefList<>(LocatorDef.class);

    //  ● Private methods
    /** Requires an explicit registration name before applying descriptor defaults. */
    private static void checkName(String name, String kind) {
        if (name == null || name.isBlank()) {
            throw new IllegalArgumentException("A " + kind + " name is required.");
        }
    }

    /** Applies a lookup schema without replacing application fields or custom list SQL. */
    private static ModuleDef registerLookupListModule(String tableName, String name, String titleKey,
            boolean withCode, boolean withIsActive, boolean update, DataFieldType keyType) {
        var schema = DataTableDef.createLookup(tableName, withCode, withIsActive, keyType);
        if (name == null) {
            name = tableName;
        }
        checkName(name, "module");
        var existing = update ? modules.find(name) : null;
        var module = existing == null ? new ModuleDef() : existing;
        if (existing == null) {
            module.setName(name);
        }
        var table = module.table();
        var key = table.findField(table.keyField());
        if (keyType != null && key != null && key.dataType() != keyType) {
            throw new IllegalStateException("Lookup module '" + name + "' already uses " + key.dataType()
                    + " for its primary key. Requested type: " + keyType + ".");
        }
        String previousSql = "select * from " + table.name();
        String sql = "select * from " + tableName;
        table.setName(tableName);
        if (titleKey != null) {
            module.setTitleKey(titleKey);
        }
        module.setSingleSelect(true).setUseFilters(false);
        var select = module.selectList().find("DEFAULT");
        if (module.selectList().isEmpty()) {
            module.selectList().add("DEFAULT", sql).setUseFilters(false).setOwner(module);
        } else if (select != null && previousSql.equals(select.sqlText())) {
            select.setSqlText(sql);
        }
        for (var col : schema.fields()) {
            String fieldName = col.isPrimaryKey() ? table.keyField() : col.name();
            if (table.findField(fieldName) != null) {
                continue;
            }
            if (col.isPrimaryKey()) {
                table.addId(fieldName, col.dataType(), TableDef.keyFlags(), col.length()).setNullable(false);
            } else {
                var flags = col.required() ? EnumSet.of(FieldFlags.Required) : EnumSet.noneOf(FieldFlags.class);
                var field = table.addField(fieldName, col.dataType(), col.length(), flags);
                field.setNullable(!col.required());
                if ("IsActive".equals(col.name())) {
                    field.setDefaultValue("true");
                }
            }
        }
        if (existing == null) {
            modules.add(module);
        }
        return module;
    }

    //  ● Construction
    /** Prevents construction of this utility class. */
    private DataRegistry() {
    }

    //  ● Modules
    /** Creates an initialized module by registered name without a user context. */
    public static DataModule createModule(String name) throws SQLException {
        return modules.get(name).create();
    }
    /** Creates an initialized module for the supplied session or request. */
    public static DataModule createModule(String name, UserContext context) throws SQLException {
        return modules.get(name).create(context);
    }
    /** Returns the live collection of named modules. */
    public static DefList<ModuleDef> modules() {
        return modules;
    }
    /** Registers a module with a top table and a default list SELECT. */
    public static ModuleDef addModule(String name) {
        return addModule(name, null);
    }
    /** Registers a module with a top table and a default list SELECT. */
    public static ModuleDef addModule(String name, String titleKey) {
        return addModule(name, titleKey, null);
    }
    /** Registers a module with a top table and a default list SELECT. */
    public static ModuleDef addModule(String name, String titleKey, String className) {
        return addModule(name, titleKey, className, null);
    }
    /** Registers a module with a top table and a default list SELECT. */
    public static ModuleDef addModule(String name, String titleKey, String className,
            String listSelectSql) {
        return addModule(name, titleKey, className, listSelectSql, false);
    }
    /** Registers a module with a top table and a default list SELECT. */
    public static ModuleDef addModule(String name, String titleKey, String className,
            String listSelectSql, boolean isSingleSelect) {
        return addModule(name, titleKey, className, listSelectSql, isSingleSelect, null);
    }
    /** Registers a module with a top table and a default list SELECT. */
    public static ModuleDef addModule(String name, String titleKey, String className,
            String listSelectSql, boolean isSingleSelect, EnumSet<UserLevel> securityLevel) {
        checkName(name, "module");
        var module = new ModuleDef();
        module.setName(name);
        module.setTitleKey(titleKey);
        module.setClassName(className).setSingleSelect(isSingleSelect);
        if (securityLevel != null) {
            module.setSecurityLevel(securityLevel);
        }
        module.table().setName(name);
        String sql = listSelectSql == null || listSelectSql.isBlank() ? "select * from " + name : listSelectSql;
        module.selectList().add("DEFAULT", sql).setOwner(module);
        modules.add(module);
        return module;
    }
    /** Updates supplied settings in place or registers a new module. */
    public static ModuleDef addOrUpdateModule(String name) {
        return addOrUpdateModule(name, null);
    }
    /** Updates supplied settings in place or registers a new module. */
    public static ModuleDef addOrUpdateModule(String name, String titleKey) {
        return addOrUpdateModule(name, titleKey, null);
    }
    /** Updates supplied settings in place or registers a new module. */
    public static ModuleDef addOrUpdateModule(String name, String titleKey, String className) {
        return addOrUpdateModule(name, titleKey, className, null);
    }
    /** Updates supplied settings in place or registers a new module. */
    public static ModuleDef addOrUpdateModule(String name, String titleKey, String className,
            String listSelectSql) {
        return addOrUpdateModule(name, titleKey, className, listSelectSql, null);
    }
    /** Updates supplied settings in place or registers a new module. */
    public static ModuleDef addOrUpdateModule(String name, String titleKey, String className,
            String listSelectSql, Boolean isSingleSelect) {
        return addOrUpdateModule(name, titleKey, className, listSelectSql, isSingleSelect, null);
    }
    /** Updates supplied settings in place or registers a new module. */
    public static ModuleDef addOrUpdateModule(String name, String titleKey, String className,
            String listSelectSql, Boolean isSingleSelect, EnumSet<UserLevel> securityLevel) {
        checkName(name, "module");
        var module = modules.find(name);
        if (module == null) {
            return addModule(name, titleKey, className, listSelectSql, Boolean.TRUE.equals(isSingleSelect), securityLevel);
        }
        if (titleKey != null) {
            module.setTitleKey(titleKey);
        }
        if (className != null) {
            module.setClassName(className);
        }
        if (isSingleSelect != null) {
            module.setSingleSelect(isSingleSelect);
        }
        if (securityLevel != null) {
            module.setSecurityLevel(securityLevel);
        }
        if (listSelectSql != null) {
            if (module.selectList().isEmpty()) {
                module.selectList().add("DEFAULT", listSelectSql).setOwner(module);
            } else {
                module.selectList().getFirst().setSqlText(listSelectSql);
            }
        }
        return module;
    }

    //  ● Lookup list modules
    /** Registers a lookup module with a name field. */
    public static ModuleDef addLookupListModule(String tableName) {
        return addLookupListModule(tableName, null);
    }
    /** Registers a lookup module with a name field. */
    public static ModuleDef addLookupListModule(String tableName, String name) {
        return addLookupListModule(tableName, name, null);
    }
    /** Registers a lookup module with a name field. */
    public static ModuleDef addLookupListModule(String tableName, String name, String titleKey) {
        return addLookupListModule(tableName, name, titleKey, null);
    }
    /** Registers a lookup module with a name field. */
    public static ModuleDef addLookupListModule(String tableName, String name,
            String titleKey, DataFieldType keyType) {
        return registerLookupListModule(tableName, name, titleKey, false, false, false, keyType);
    }
    /** Registers a lookup module with code and name fields. */
    public static ModuleDef addLookupListModuleWithCode(String tableName) {
        return addLookupListModuleWithCode(tableName, null);
    }
    /** Registers a lookup module with code and name fields. */
    public static ModuleDef addLookupListModuleWithCode(String tableName, String name) {
        return addLookupListModuleWithCode(tableName, name, null);
    }
    /** Registers a lookup module with code and name fields. */
    public static ModuleDef addLookupListModuleWithCode(String tableName, String name, String titleKey) {
        return addLookupListModuleWithCode(tableName, name, titleKey, null);
    }
    /** Registers a lookup module with code and name fields. */
    public static ModuleDef addLookupListModuleWithCode(String tableName, String name,
            String titleKey, DataFieldType keyType) {
        return registerLookupListModule(tableName, name, titleKey, true, false, false, keyType);
    }
    /** Registers a lookup module with code, name and active fields. */
    public static ModuleDef addLookupListModuleWithCodeAndIsActive(String tableName) {
        return addLookupListModuleWithCodeAndIsActive(tableName, null);
    }
    /** Registers a lookup module with code, name and active fields. */
    public static ModuleDef addLookupListModuleWithCodeAndIsActive(String tableName, String name) {
        return addLookupListModuleWithCodeAndIsActive(tableName, name, null);
    }
    /** Registers a lookup module with code, name and active fields. */
    public static ModuleDef addLookupListModuleWithCodeAndIsActive(String tableName, String name,
            String titleKey) {
        return addLookupListModuleWithCodeAndIsActive(tableName, name, titleKey, null);
    }
    /** Registers a lookup module with code, name and active fields. */
    public static ModuleDef addLookupListModuleWithCodeAndIsActive(String tableName, String name,
            String titleKey, DataFieldType keyType) {
        return registerLookupListModule(tableName, name, titleKey, true, true, false, keyType);
    }
    /** Completes or registers a lookup module with a name field. */
    public static ModuleDef addOrUpdateLookupListModule(String tableName) {
        return addOrUpdateLookupListModule(tableName, null);
    }
    /** Completes or registers a lookup module with a name field. */
    public static ModuleDef addOrUpdateLookupListModule(String tableName, String name) {
        return addOrUpdateLookupListModule(tableName, name, null);
    }
    /** Completes or registers a lookup module with a name field. */
    public static ModuleDef addOrUpdateLookupListModule(String tableName, String name, String titleKey) {
        return addOrUpdateLookupListModule(tableName, name, titleKey, null);
    }
    /** Completes or registers a lookup module with a name field. */
    public static ModuleDef addOrUpdateLookupListModule(String tableName, String name,
            String titleKey, DataFieldType keyType) {
        return registerLookupListModule(tableName, name, titleKey, false, false, true, keyType);
    }
    /** Completes or registers a lookup module with code and name fields. */
    public static ModuleDef addOrUpdateLookupListModuleWithCode(String tableName) {
        return addOrUpdateLookupListModuleWithCode(tableName, null);
    }
    /** Completes or registers a lookup module with code and name fields. */
    public static ModuleDef addOrUpdateLookupListModuleWithCode(String tableName, String name) {
        return addOrUpdateLookupListModuleWithCode(tableName, name, null);
    }
    /** Completes or registers a lookup module with code and name fields. */
    public static ModuleDef addOrUpdateLookupListModuleWithCode(String tableName, String name,
            String titleKey) {
        return addOrUpdateLookupListModuleWithCode(tableName, name, titleKey, null);
    }
    /** Completes or registers a lookup module with code and name fields. */
    public static ModuleDef addOrUpdateLookupListModuleWithCode(String tableName, String name,
            String titleKey, DataFieldType keyType) {
        return registerLookupListModule(tableName, name, titleKey, true, false, true, keyType);
    }
    /** Completes or registers a lookup module with code, name and active fields. */
    public static ModuleDef addOrUpdateLookupListModuleWithCodeAndIsActive(String tableName) {
        return addOrUpdateLookupListModuleWithCodeAndIsActive(tableName, null);
    }
    /** Completes or registers a lookup module with code, name and active fields. */
    public static ModuleDef addOrUpdateLookupListModuleWithCodeAndIsActive(String tableName, String name) {
        return addOrUpdateLookupListModuleWithCodeAndIsActive(tableName, name, null);
    }
    /** Completes or registers a lookup module with code, name and active fields. */
    public static ModuleDef addOrUpdateLookupListModuleWithCodeAndIsActive(String tableName, String name,
            String titleKey) {
        return addOrUpdateLookupListModuleWithCodeAndIsActive(tableName, name, titleKey, null);
    }
    /** Completes or registers a lookup module with code, name and active fields. */
    public static ModuleDef addOrUpdateLookupListModuleWithCodeAndIsActive(String tableName, String name,
            String titleKey, DataFieldType keyType) {
        return registerLookupListModule(tableName, name, titleKey, true, true, true, keyType);
    }

    //  ● Configuration
    /** Returns the live collection of configuration property definitions. */
    public static DefList<ConfigPropertyDef> configProperties() {
        return configProperties;
    }
    /** Registers and returns a new property with its default metadata. */
    public static ConfigPropertyDef addConfigProperty(String name) {
        checkName(name, "configuration property");
        var definition = new ConfigPropertyDef();
        definition.setName(name);
        configProperties.add(definition);
        return definition;
    }

    //  ● Code providers
    /** Returns the live collection of named business code providers. */
    public static DefList<CodeProviderDef> codeProviders() {
        return codeProviders;
    }
    /** Registers a new provider and rejects duplicate names regardless of case. */
    public static CodeProviderDef addCodeProvider(String name) {
        checkName(name, "code provider");
        var definition = new CodeProviderDef();
        definition.setName(name);
        codeProviders.add(definition);
        return definition;
    }
    /** Returns the existing provider unchanged or registers a new one. */
    public static CodeProviderDef addOrUpdateCodeProvider(String name) {
        checkName(name, "code provider");
        return codeProviders.findOrAdd(name);
    }

    //  ● Lookups
    /** Returns the live collection of lookup definitions. */
    public static DefList<LookupDef> lookups() {
        return lookups;
    }
    /** Registers a new lookup for configuration by the caller. Duplicate names are rejected. */
    public static LookupDef addLookup(String name) {
        checkName(name, "lookup");
        var definition = new LookupDef();
        definition.setName(name);
        lookups.add(definition);
        return definition;
    }
    /** Returns the existing lookup unchanged or registers a new one. */
    public static LookupDef addOrUpdateLookup(String name) {
        checkName(name, "lookup");
        return lookups.findOrAdd(name);
    }

    //  ● Locators
    /** Returns the live collection of locator definitions. */
    public static DefList<LocatorDef> locators() {
        return locators;
    }
    /** Registers a new locator for configuration by the caller. Duplicate names are rejected. */
    public static LocatorDef addLocator(String name) {
        checkName(name, "locator");
        var definition = new LocatorDef();
        definition.setName(name);
        locators.add(definition);
        return definition;
    }
    /** Returns the existing locator unchanged or registers a new one. */
    public static LocatorDef addOrUpdateLocator(String name) {
        checkName(name, "locator");
        return locators.findOrAdd(name);
    }

    //  ● Select views
    /** Returns the registered independent queries. */
    public static DefList<SelectViewDef> selectViews() {
        return selectViews;
    }
    /** Creates a registered view without a user context. */
    public static SelectView createSelectView(String name) {
        return selectViews.get(name).create();
    }
    /** Creates a registered view for the supplied session or request. */
    public static SelectView createSelectView(String name, UserContext context) {
        return selectViews.get(name).create(context);
    }
    /** Registers a named independent SELECT. */
    public static SelectViewDef addSelectView(String name, String sqlText) {
        return addSelectView(name, sqlText, null);
    }
    /** Registers a named independent SELECT. */
    public static SelectViewDef addSelectView(String name, String sqlText, String titleKey) {
        return addSelectView(name, sqlText, titleKey, null);
    }
    /** Registers a named independent SELECT. */
    public static SelectViewDef addSelectView(String name, String sqlText, String titleKey,
            String className) {
        return addSelectView(name, sqlText, titleKey, className, null);
    }
    /** Registers a named independent SELECT. */
    public static SelectViewDef addSelectView(String name, String sqlText, String titleKey,
            String className, String connectionName) {
        return addSelectView(name, sqlText, titleKey, className, connectionName, null);
    }
    /** Registers a named independent SELECT. */
    public static SelectViewDef addSelectView(String name, String sqlText, String titleKey,
            String className, String connectionName, EnumSet<UserLevel> securityLevel) {
        checkName(name, "select view");
        if (sqlText == null || sqlText.isBlank()) {
            throw new IllegalArgumentException("A select view requires SQL text.");
        }
        var view = new SelectViewDef();
        view.setName(name);
        view.setTitleKey(titleKey);
        view.setClassName(className).setConnectionName(connectionName);
        if (securityLevel != null) {
            view.setSecurityLevel(securityLevel);
        }
        var select = new SelectDef();
        select.setName(name);
        select.setSqlText(sqlText);
        view.setSelect(select);
        selectViews.add(view);
        return view;
    }
    /** Applies supplied settings while preserving the existing filters. */
    public static SelectViewDef addOrUpdateSelectView(String name) {
        return addOrUpdateSelectView(name, null);
    }
    /** Applies supplied settings while preserving the existing filters. */
    public static SelectViewDef addOrUpdateSelectView(String name, String sqlText) {
        return addOrUpdateSelectView(name, sqlText, null);
    }
    /** Applies supplied settings while preserving the existing filters. */
    public static SelectViewDef addOrUpdateSelectView(String name, String sqlText, String titleKey) {
        return addOrUpdateSelectView(name, sqlText, titleKey, null);
    }
    /** Applies supplied settings while preserving the existing filters. */
    public static SelectViewDef addOrUpdateSelectView(String name, String sqlText, String titleKey,
            String className) {
        return addOrUpdateSelectView(name, sqlText, titleKey, className, null);
    }
    /** Applies supplied settings while preserving the existing filters. */
    public static SelectViewDef addOrUpdateSelectView(String name, String sqlText, String titleKey,
            String className, String connectionName) {
        return addOrUpdateSelectView(name, sqlText, titleKey, className, connectionName, null);
    }
    /** Applies supplied settings while preserving the existing filters. */
    public static SelectViewDef addOrUpdateSelectView(String name, String sqlText, String titleKey,
            String className, String connectionName, EnumSet<UserLevel> securityLevel) {
        checkName(name, "select view");
        var view = selectViews.find(name);
        if (view == null) {
            return addSelectView(name, sqlText, titleKey, className, connectionName, securityLevel);
        }
        if (sqlText != null) {
            if (sqlText.isBlank()) {
                throw new IllegalArgumentException("A select view requires SQL text.");
            }
            if (view.select() == null) {
                var select = new SelectDef();
                select.setName(view.name());
                view.setSelect(select);
            }
            view.select().setSqlText(sqlText);
        }
        if (titleKey != null) {
            view.setTitleKey(titleKey);
        }
        if (className != null) {
            view.setClassName(className);
        }
        if (connectionName != null) {
            view.setConnectionName(connectionName);
        }
        if (securityLevel != null) {
            view.setSecurityLevel(securityLevel);
        }
        return view;
    }
}
