/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.data;

/** Defines the seven system tables and the initial company for version one. */
public class SystemSchemaVersion1 extends SchemaVersionDef {
    //  ● Private methods
    /** All system keys remain strings regardless of the application key convention. */
    private static DataTableDef createTable(String name) {
        var table = new DataTableDef();
        table.setName(name);
        table.addId().setDataType(DataFieldType.String);
        return table;
    }
    /** Defines one translation per language and resource key. */
    private static DataTableDef createResourcesTable(String languageTableName) {
        var table = createTable(DbConfig.sysStrResTableName());
        table.addString("LanguageId", 40, true).setForeignKey(languageTableName + ".Id");
        table.addString("ResKey", 96, true);
        table.addTextBlob("ResValue", true);
        table.addUniqueConstraint("LanguageId, ResKey");
        return table;
    }
    /** Captures the table name and its neutral SQL at registration time. */
    private static void addTable(SchemaVersion version, DataTableDef table) {
        var item = new SchemaItem();
        item.setName(table.name());
        item.setSqlText(table.getDefText());
        version.tables().add(item);
    }

    //  ● Construction
    /** Creates the initial system schema definition. */
    public SystemSchemaVersion1() {
    }

    //  ● System table definitions
    /** Defines the counters and reset state used by business code providers. */
    static DataTableDef createNumberSeriesTable() {
        var table = createTable(DbConfig.sysNumberSeriesTableName());
        table.addString("Code", 40, true).setUnique();
        table.addString("Name", 96, true).setUnique();
        table.addString("Pattern", 64, true);
        table.addInteger("ResetPeriodId", true, "0");
        table.addInteger("NextNumber", true, "1");
        table.addString("LastResetValue", 16);
        table.addBoolean("IsActive", true, "1");
        return table;
    }
    /** Defines available languages and their optional culture mapping. */
    static DataTableDef createLanguageTable() {
        var table = createTable(DbConfig.sysLangTableName());
        table.addString("Code", 16, true).setUnique();
        table.addString("Name", 96, true).setUnique();
        table.addString("CultureName", 32);
        table.addBoolean("IsDefault", true, "0");
        table.addBoolean("IsActive", true, "1");
        return table;
    }
    /** Defines application accounts and profile fields. */
    static DataTableDef createAppUserTable() {
        var table = createTable(DbConfig.sysAppUserTableName());
        table.addString("UserName", 64, true).setUnique();
        table.addString("Password", 512, true);
        table.addString("Salt", 256, true);
        table.addString("FullName", 96, true);
        table.addInteger("UserLevelId", true);
        table.addString("CultureCode", 16);
        table.addString("Email", 96);
        table.addString("Phone", 40);
        table.addDateTime("LastLoginAt");
        table.addDateTime("PasswordChangedAt");
        table.addBoolean("IsActive", true, "1");
        table.addTextBlob("Remarks");
        return table;
    }
    /** Defines companies with unique business codes. */
    static DataTableDef createCompanyTable() {
        var table = createTable(DbConfig.sysCompanyTableName());
        table.addString("Code", 40, true).setUnique();
        table.addString("Name", 96, true);
        return table;
    }
    /** Defines scoped settings and the optional reference to the modifying user. */
    static DataTableDef createConfigTable(String appUserTableName) {
        var table = createTable(DbConfig.sysConfigTableName());
        table.addInteger("ScopeId", true);
        table.addString("OwnerKey", 96, true);
        table.addString("Name", 128, true);
        table.addString("ConfigValue", 512);
        table.addTextBlob("TextValue");
        table.addDateTime("ModifiedAt");
        table.addString("ModifiedBy", 40).setForeignKey(appUserTableName + ".Id");
        table.addUniqueConstraint("ScopeId, OwnerKey, Name");
        return table;
    }
    /** Defines log records with a fixed-width UTC timestamp. */
    static DataTableDef createLogTable() {
        var table = createTable(DbConfig.sysLogTableName());
        table.addInteger("LogYear", true);
        table.addInteger("LogMonth", true);
        table.addInteger("LogDayOfMonth", true);
        table.addString("LogTime", 23, true);
        table.addString("LogUser", 96);
        table.addString("LogHost", 96);
        table.addString("LogLevel", 96, true);
        table.addString("LogSource", 512);
        table.addString("LogScope", 512);
        table.addString("LogEventId", 96);
        table.addTextBlob("LogMessage");
        return table;
    }

    //  ● Registration
    /** Registers parent tables before dependents and seeds the company after the first commit. */
    @Override
    protected void registerInternal(SchemaVersion version) {
        var languages = createLanguageTable();
        var users = createAppUserTable();
        var companies = createCompanyTable();
        addTable(version, createNumberSeriesTable());
        addTable(version, languages);
        addTable(version, createResourcesTable(languages.name()));
        addTable(version, users);
        addTable(version, companies);
        addTable(version, createConfigTable(users.name()));
        addTable(version, createLogTable());
        version.statementsAfter().add("""
                INSERT INTO %1$s (Id, Code, Name)
                SELECT '%2$s', '001', 'DEFAULT'
                FROM (SELECT COUNT(*) AS ExistingCount
                      FROM %1$s
                      WHERE Id = '%2$s') CompanySeed
                WHERE CompanySeed.ExistingCount = 0""".formatted(companies.name(), SystemSchema.DEFAULT_COMPANY_ID));
    }

    //  ● Properties
    /** Returns the initial system version number. */
    @Override
    public int versionNumber() {
        return 1;
    }
}
