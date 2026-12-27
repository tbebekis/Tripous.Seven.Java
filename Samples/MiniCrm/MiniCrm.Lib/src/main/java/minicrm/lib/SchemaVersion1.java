/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package minicrm.lib;

import tripous.data.*;
import tripous.samples.SessionSchema;

/** Registers customers, contacts, activity types, activities and session storage. */
public class SchemaVersion1 extends SchemaVersionDef {
    //  ● Schema registration
    /** Creates the tables in dependency order. */
    @Override
    protected void registerInternal(SchemaVersion version) {
        var tblCustomer = new SchemaItem();
        tblCustomer.setName("Customer");
        tblCustomer.setSqlText("""
                CREATE TABLE Customer (
                   Id @NVARCHAR(40) @NOT_NULL primary key,
                   Code @NVARCHAR(40) @NOT_NULL,
                   Name @NVARCHAR(128) @NOT_NULL,
                   Email @NVARCHAR(96) @NULL,
                   Phone @NVARCHAR(40) @NULL,
                   Website @NVARCHAR(128) @NULL,
                   City @NVARCHAR(96) @NULL,
                   IsActive @BOOL default 1 @NOT_NULL,
                   CreatedAt @DATE_TIME @NOT_NULL,
                   UpdatedAt @DATE_TIME @NOT_NULL,
                   Notes @NBLOB_TEXT @NULL,
                   CONSTRAINT UQ_Customer_Code UNIQUE (Code),
                   CONSTRAINT UQ_Customer_Name UNIQUE (Name)
                )
                """);
        version.tables().add(tblCustomer);
        var tblContact = new SchemaItem();
        tblContact.setName("Contact");
        tblContact.setSqlText("""
                CREATE TABLE Contact (
                   Id @NVARCHAR(40) @NOT_NULL primary key,
                   CustomerId @NVARCHAR(40) @NOT_NULL,
                   FirstName @NVARCHAR(64) @NOT_NULL,
                   LastName @NVARCHAR(64) @NOT_NULL,
                   JobTitle @NVARCHAR(96) @NULL,
                   Email @NVARCHAR(96) @NULL,
                   Phone @NVARCHAR(40) @NULL,
                   IsPrimaryContact @BOOL default 0 @NOT_NULL,
                   Notes @NBLOB_TEXT @NULL,
                   FOREIGN KEY (CustomerId) REFERENCES Customer(Id)
                )
                """);
        version.tables().add(tblContact);
        var tblActivityType = new SchemaItem();
        tblActivityType.setName("ActivityType");
        tblActivityType.setSqlText("""
                CREATE TABLE ActivityType (
                   Id integer @NOT_NULL primary key,
                   Name @NVARCHAR(64) @NOT_NULL,
                   DisplayOrder integer @NOT_NULL
                )
                """);
        version.tables().add(tblActivityType);
        var tblActivity = new SchemaItem();
        tblActivity.setName("Activity");
        tblActivity.setSqlText("""
                CREATE TABLE Activity (
                   Id @NVARCHAR(40) @NOT_NULL primary key,
                   CustomerId @NVARCHAR(40) @NOT_NULL,
                   ContactId @NVARCHAR(40) @NULL,
                   ActivityDate @DATE_TIME @NOT_NULL,
                   ActivityTypeId integer @NOT_NULL,
                   Subject @NVARCHAR(128) @NOT_NULL,
                   Description @NVARCHAR(4000) @NULL,
                   IsClosed @BOOL default 0 @NOT_NULL,
                   FOREIGN KEY (CustomerId) REFERENCES Customer(Id),
                   FOREIGN KEY (ContactId) REFERENCES Contact(Id),
                   FOREIGN KEY (ActivityTypeId) REFERENCES ActivityType(Id)
                )
                """);
        version.tables().add(tblActivity);
        SessionSchema.registerSessionTables(version);
    }
    /** Returns the schema version. */
    @Override
    public int versionNumber() {
        return 1;
    }
}
