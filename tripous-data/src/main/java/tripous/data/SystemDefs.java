/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.data;

import tripous.Sys;
import tripous.TypeStore;
import tripous.UserLevel;

import java.util.EnumSet;
import java.util.StringJoiner;
import java.util.function.ToIntFunction;

/** Registers administration modules using the same definitions as the system schema. */
public final class SystemDefs {
    //  ● Definition helpers
    /** Builds SQL CASE branches from the stored enum values and their lookup names. */
    private static <T extends Enum<T>> String buildEnumCases(T[] values, ToIntFunction<T> code) {
        var cases = new StringJoiner("\n");
        for (var value : values) {
            cases.add("        when " + code.applyAsInt(value) + " then '" + value.name() + "'");
        }
        return cases.toString();
    }
    /** Includes every stored mask, even combinations with God excluded from the editor. */
    private static String buildUserLevelCases() {
        var cases = new StringJoiner("\n");
        for (var level : UserLevelLookupSource.levels) {
            cases.add("        when " + level.value() + " then '" + level.text() + "'");
        }
        return cases.toString();
    }
    /** Copies the system fields into an independent module without registering it. */
    private static ModuleDef createSingleTableModule(DataTableDef schema, String name, String title,
            Class<? extends DataModule> moduleType, String connectionName) {
        var definition = new ModuleDef();
        definition.setName(name);
        definition.setTitleKey(title);
        definition.setConnectionName(connectionName == null ? DbConfig.defaultConnectionName() : connectionName);
        definition.setClassName(moduleType.getName()).setSecurityLevel(UserLevel.Admin).setSingleSelect(true);
        var table = definition.table();
        table.setName(schema.name());
        for (var col : schema.fields()) {
            if (col.isPrimaryKey()) {
                table.addId(col.name(), col.dataType(), TableDef.keyFlags(), col.length()).setNullable(false);
                continue;
            }
            var flags = col.required() ? EnumSet.of(FieldFlags.Required) : EnumSet.noneOf(FieldFlags.class);
            var field = table.addField(col.name(), col.dataType(), col.length(), flags);
            field.setNullable(!col.required());
            String value = col.defaultExpression();
            if (value != null && !value.isBlank()) {
                field.setDefaultValue(col.dataType() == DataFieldType.Boolean ? Boolean.toString(Sys.toBoolean(value)) : value);
            }
        }
        return definition;
    }
    /** Registers a default list that leaves large text fields in the item only. */
    private static ModuleDef registerSingleTableModule(DataTableDef schema, String name, String title,
            String orderBy, String connectionName) {
        var definition = createSingleTableModule(schema, name, title, DataModule.class, connectionName);
        var fields = new StringJoiner(", ");
        for (var col : schema.fields()) {
            if (col.dataType() != DataFieldType.TextBlob) {
                fields.add(col.name());
            }
        }
        var select = definition.selectList().add("Default",
                "select " + fields + " from " + schema.name() + " order by " + orderBy);
        for (var col : schema.fields()) {
            if (col.dataType() == DataFieldType.Boolean) {
                select.setColumnType(col.name(), DataColumnType.Boolean);
            }
        }
        DataRegistry.modules().add(definition);
        return definition;
    }

    //  ● Construction
    /** Prevents construction of this utility class. */
    private SystemDefs() {
    }

    //  ● System log
    /** Creates an independent log definition without adding it to the application registry. */
    public static ModuleDef createSysLogModule(String connectionName) {
        var schema = SystemSchemaVersion1.createLogTable();
        TypeStore.register(SysLogDataModule.class);
        var definition = createSingleTableModule(schema, "SysLog", "System log", SysLogDataModule.class, connectionName);
        definition.table().getField("LogMessage").setMaxLength(-1).setLargeMemo();
        var select = definition.selectList().add("Default", """
                select Id, LogTime, LogUser, LogHost, LogLevel, LogSource, LogScope, LogEventId,
                       LogYear, LogMonth, LogDayOfMonth
                from %s
                order by LogTime desc, Id""".formatted(schema.name()));
        select.addFilter("LogTime").setConditionOp(ConditionOp.Between).setTitleKey("UTC timestamp");
        select.addFilter("Level", "LogLevel");
        select.addFilter("LogUser").setTitleKey("User");
        select.addFilter("Source", "LogSource");
        select.addFilter("Host", "LogHost");
        select.addFilter("Scope", "LogScope");
        select.addFilter("Year", "LogYear", DataFieldType.Integer);
        select.addFilter("Month", "LogMonth", DataFieldType.Integer);
        select.addFilter("DayOfMonth", "LogDayOfMonth", DataFieldType.Integer).setTitleKey("Day of Month");
        return definition;
    }
    /** Registers the system log on the default connection. */
    public static ModuleDef registerSysLogModule() {
        return registerSysLogModule(null);
    }
    /** Registers the administrative log reader with timestamp and source filters. */
    public static ModuleDef registerSysLogModule(String connectionName) {
        var definition = createSysLogModule(connectionName);
        DataRegistry.modules().add(definition);
        return definition;
    }

    //  ● Application users
    /** Registers the profile editor on the default connection. */
    public static ModuleDef registerAppUsersModule() {
        return registerAppUsersModule(null);
    }
    /** Registers the administrative profile projection, user levels and active language choices. */
    public static ModuleDef registerAppUsersModule(String connectionName) {
        var schema = SystemSchemaVersion1.createAppUserTable();
        schema.fields().removeIf(col -> col.name().equalsIgnoreCase("Password") || col.name().equalsIgnoreCase("Salt"));
        TypeStore.register(SysAppUserDataModule.class);
        var definition = createSingleTableModule(schema, "SysAppUsers", "Application users",
                SysAppUserDataModule.class, connectionName);
        TypeStore.register(UserLevel.class);
        TypeStore.register(UserLevelLookupSource.class);
        var levels = DataRegistry.lookups().find("UserLevel");
        if (levels == null) {
            levels = DataRegistry.addLookup("UserLevel");
            levels.setClassName(UserLevelLookupSource.class.getName());
        }
        var level = definition.table().getField("UserLevelId");
        level.setTitleKey("User Level");
        level.setLookupSource(levels.name());
        var cultures = DataRegistry.lookups().find("AppUserCulture");
        if (cultures == null) {
            cultures = DataRegistry.addLookup("AppUserCulture");
        }
        cultures.setConnectionName(connectionName).setValueField("CultureName").setDisplayField("Name")
                .setUseNullItem(true).setSqlText("""
                        select CultureName, Name
                        from %s
                        where (IsActive is not null and IsActive <> 0) and trim(CultureName) like '_%%'
                        order by case when IsDefault is not null and IsDefault <> 0 then 1 else 0 end desc, Name""".formatted(DbConfig.sysLangTableName()));
        var culture = definition.table().getField("CultureCode");
        culture.setTitleKey("Language");
        culture.setLookupSource(cultures.name());
        for (var field : definition.table().fields()) {
            if (!SysAppUserDataModule.isEditableProfileField(field.name())) {
                field.addFlags(FieldFlags.ReadOnlyUI);
                if (!field.name().equalsIgnoreCase(definition.table().keyField())) {
                    field.addFlags(FieldFlags.NoInsertUpdate);
                }
            }
        }
        definition.table().getField("Remarks").setMaxLength(-1).setLargeMemo();
        var select = definition.selectList().add("Default", """
                select Id, UserName, FullName,
                    trim(case UserLevelId
                %s
                        else ''
                    end) as UserLevel,
                    CultureCode, Email, Phone, LastLoginAt, PasswordChangedAt, IsActive
                from %s
                order by UserName""".formatted(buildUserLevelCases(), schema.name()));
        select.setColumnType("UserLevel", DataColumnType.Text);
        select.setColumnType("LastLoginAt", DataColumnType.DateTime);
        select.setColumnType("PasswordChangedAt", DataColumnType.DateTime);
        select.setColumnType("IsActive", DataColumnType.Boolean);
        select.addFilter("UserName");
        select.addFilter("FullName");
        select.addFilter("UserLevel").setConditionOp(ConditionOp.Contains).setTitleKey("User Level");
        select.addFilter("CultureCode");
        select.addFilter("Email");
        select.addFilter("Phone");
        select.addFilter("LastLoginAt", null, DataFieldType.DateTime);
        select.addFilter("PasswordChangedAt", null, DataFieldType.DateTime);
        select.addFilter("IsActive", null, DataFieldType.Boolean);
        DataRegistry.modules().add(definition);
        return definition;
    }

    //  ● Companies and configuration
    /** Registers companies on the default connection. */
    public static ModuleDef registerCompanyModule() {
        return registerCompanyModule(null);
    }
    /** Registers companies ordered by business code. */
    public static ModuleDef registerCompanyModule(String connectionName) {
        return registerSingleTableModule(SystemSchemaVersion1.createCompanyTable(), "SysCompany", "Company",
                "Code", connectionName);
    }
    /** Registers stored configuration values on the default connection. */
    public static ModuleDef registerConfigModule() {
        return registerConfigModule(null);
    }
    /** Registers configuration values grouped by scope and owner. */
    public static ModuleDef registerConfigModule(String connectionName) {
        var schema = SystemSchemaVersion1.createConfigTable(DbConfig.sysAppUserTableName());
        return registerSingleTableModule(schema, "SysConfig", "SYS_CONFIG", "ScopeId, OwnerKey, Name", connectionName);
    }

    //  ● Languages
    /** Registers languages on the default connection. */
    public static ModuleDef registerLanguagesModule() {
        return registerLanguagesModule(null);
    }
    /** Registers languages with a code that editors can set during insertion only. */
    public static ModuleDef registerLanguagesModule(String connectionName) {
        var schema = SystemSchemaVersion1.createLanguageTable();
        var definition = createSingleTableModule(schema, "SysLang", "Languages", DataModule.class, connectionName);
        definition.table().getField("Code").addFlags(FieldFlags.ReadOnlyEdit);
        var select = definition.selectList().add("Default",
                "select Id, Code, Name, CultureName, IsDefault, IsActive from " + schema.name() + " order by Code");
        select.setColumnType("IsDefault", DataColumnType.Boolean);
        select.setColumnType("IsActive", DataColumnType.Boolean);
        select.addFilter("Name");
        select.addFilter("Code");
        select.addFilter("CultureName");
        select.addFilter("IsActive", null, DataFieldType.Boolean);
        select.addFilter("IsDefault", null, DataFieldType.Boolean);
        DataRegistry.modules().add(definition);
        return definition;
    }

    //  ● Number series
    /** Registers number series on the default connection. */
    public static ModuleDef registerNumberSeriesModule() {
        return registerNumberSeriesModule(null);
    }
    /** Registers the reset period lookup and exposes period names in the list. */
    public static ModuleDef registerNumberSeriesModule(String connectionName) {
        var schema = SystemSchemaVersion1.createNumberSeriesTable();
        var definition = createSingleTableModule(schema, "SysNumberSeries", "Number Series",
                DataModule.class, connectionName);
        TypeStore.register(ResetPeriod.class);
        String lookupName = ResetPeriod.class.getSimpleName();
        var periods = DataRegistry.lookups().find(lookupName);
        if (periods == null) {
            periods = DataRegistry.addLookup(lookupName);
            periods.setEnumTypeName(ResetPeriod.class.getName());
        }
        var field = definition.table().getField("ResetPeriodId");
        field.setTitleKey("Reset Period");
        field.setLookupSource(periods.name());
        var select = definition.selectList().add("Default", """
                select Id, Code, Name, Pattern,
                    trim(case ResetPeriodId
                %s
                        else ''
                    end) as ResetPeriod,
                    NextNumber, LastResetValue, IsActive
                from %s
                order by Code""".formatted(buildEnumCases(ResetPeriod.values(), ResetPeriod::value), schema.name()));
        select.setColumnType("ResetPeriod", DataColumnType.Text);
        select.setColumnType("IsActive", DataColumnType.Boolean);
        select.addFilter("Name");
        select.addFilter("Code");
        select.addFilter("IsActive", null, DataFieldType.Boolean);
        select.addFilter("LastResetValue");
        select.addFilter("NextNumber", null, DataFieldType.Integer);
        select.addFilter("Pattern");
        select.addFilter("ResetPeriod").setTitleKey("Reset Period");
        DataRegistry.modules().add(definition);
        return definition;
    }
}
