/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package minicrm.lib;

import java.sql.SQLException;
import java.time.LocalDateTime;

import tripous.data.*;

/** Seeds one database and upgrades the original customer numbering pattern. */
public final class SampleData {
    private static final String entry = "MiniCrm.SampleData.Version";

    //  ● Seed records
    /** Leaves an existing language catalogue intact. */
    private static void loadLanguages(SqlStore store, SqlTransactionContext transaction) throws SQLException {
        String languages = DbConfig.sysLangTableName();
        String resources = DbConfig.sysStrResTableName();
        if (store.int64Result(transaction, "select count(*) from " + languages, 0) > 0) {
            return;
        }
        store.execSql(transaction, "INSERT INTO " + languages + " (Id, Code, Name, CultureName, IsDefault, IsActive) VALUES ('CRM-EN', 'en', 'English', 'en-US', 1, 1)");
        store.execSql(transaction, "INSERT INTO " + languages + " (Id, Code, Name, CultureName, IsDefault, IsActive) VALUES ('CRM-EL', 'el', 'Greek', 'el-GR', 0, 1)");
        store.execSql(transaction, "INSERT INTO " + resources + " (Id, LanguageId, ResKey, ResValue) VALUES ('CRM-EN-CUSTOMERS', 'CRM-EN', 'Customers', 'Customers')");
        store.execSql(transaction, "INSERT INTO " + resources + " (Id, LanguageId, ResKey, ResValue) VALUES ('CRM-EL-CUSTOMERS', 'CRM-EL', 'Customers', 'Πελάτες')");
    }
    /** Inserts the initial records in foreign key order. */
    private static void loadRecords(SqlStore store, SqlTransactionContext transaction) throws SQLException {
        store.execSql(transaction, "insert into ActivityType (Id, Name, DisplayOrder) values (1, 'Call', 10)");
        store.execSql(transaction, "insert into ActivityType (Id, Name, DisplayOrder) values (2, 'Email', 20)");
        store.execSql(transaction, "insert into ActivityType (Id, Name, DisplayOrder) values (3, 'Meeting', 30)");
        store.execSql(transaction, "insert into ActivityType (Id, Name, DisplayOrder) values (4, 'Task', 40)");
        store.execSql(transaction, """
                insert into %s (Id, Code, Name, Pattern, ResetPeriodId, NextNumber, LastResetValue, IsActive)
                values ('CUSTOMER', 'CUSTOMER', 'Customer Code', 'C-{XXXX}', 0, 3, null, 1)
                """.formatted(DbConfig.sysNumberSeriesTableName()));
        store.execSql(transaction, """
                insert into Customer (Id, Code, Name, Email, Phone, Website, City, IsActive, CreatedAt, UpdatedAt, Notes)
                values ('CUST-001', 'C-0001', 'Acme Services', 'info@acme.example', '+30 210 1000001', 'https://acme.example', 'Athens', 1, :DateValue, :DateValue, 'Sample customer used by the Mini CRM sample.')
                """, new SqlParams().add("DateValue", LocalDateTime.of(2026, 1, 10, 9, 0, 0)));
        store.execSql(transaction, """
                insert into Customer (Id, Code, Name, Email, Phone, Website, City, IsActive, CreatedAt, UpdatedAt, Notes)
                values ('CUST-002', 'C-0002', 'Northwind Trading', 'contact@northwind.example', '+30 2310 100002', 'https://northwind.example', 'Thessaloniki', 1, :DateValue, :DateValue, 'Second sample customer.')
                """, new SqlParams().add("DateValue", LocalDateTime.of(2026, 1, 11, 10, 0, 0)));
        store.execSql(transaction, """
                insert into Contact (Id, CustomerId, FirstName, LastName, JobTitle, Email, Phone, IsPrimaryContact, Notes)
                values ('CONT-001', 'CUST-001', 'Maria', 'Papadopoulou', 'Operations Manager', 'maria@acme.example', '+30 694 1000001', 1, 'Primary Acme contact.')
                """);
        store.execSql(transaction, """
                insert into Contact (Id, CustomerId, FirstName, LastName, JobTitle, Email, Phone, IsPrimaryContact, Notes)
                values ('CONT-002', 'CUST-002', 'Nikos', 'Ioannou', 'Sales Director', 'nikos@northwind.example', '+30 697 1000002', 1, 'Primary Northwind contact.')
                """);
        store.execSql(transaction, """
                insert into Activity (Id, CustomerId, ContactId, ActivityDate, ActivityTypeId, Subject, Description, IsClosed)
                values ('ACT-001', 'CUST-001', 'CONT-001', :DateValue, 1, 'Introductory call', 'Initial sample phone call with Acme.', 1)
                """, new SqlParams().add("DateValue", LocalDateTime.of(2026, 1, 12, 11, 30, 0)));
        store.execSql(transaction, """
                insert into Activity (Id, CustomerId, ContactId, ActivityDate, ActivityTypeId, Subject, Description, IsClosed)
                values ('ACT-002', 'CUST-002', 'CONT-002', :DateValue, 3, 'Product demo', 'Sample meeting activity for Northwind.', 0)
                """, new SqlParams().add("DateValue", LocalDateTime.of(2026, 1, 13, 14, 0, 0)));
    }

    //  ● Construction
    /** Prevents instantiation. */
    private SampleData() {
    }

    //  ● Loading
    /** Commits the version marker together with the seed rows or upgrade. */
    public static void load(DbConnectionInfo connection) throws SQLException {
        var ini = new DbIni(connection);
        int version = ini.readInteger(entry, 0);
        if (version >= 2) {
            return;
        }
        var store = new SqlStore(connection);
        store.execSql(transaction -> {
            if (version == 1) {
                store.execSql(transaction, "update " + DbConfig.sysNumberSeriesTableName()
                        + " set Pattern = 'C-{XXXX}' where Id = 'CUSTOMER' and Pattern = 'C-{0000}'");
            } else {
                loadRecords(store, transaction);
                loadLanguages(store, transaction);
            }
            ini.writeInteger(transaction, entry, 2);
        });
    }
}
