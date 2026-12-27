/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package passwordmanager.data;

import tripous.data.SchemaItem;
import tripous.data.SchemaVersion;
import tripous.data.SchemaVersionDef;

/** Registers the vault tables and the initial categories. */
public class SchemaVersion1 extends SchemaVersionDef {
    //  ● Schema registration
    /** Stores encrypted fields in text blobs. */
    @Override
    protected void registerInternal(SchemaVersion version) {
        var category = new SchemaItem();
        category.setName("Category");
        category.setSqlText("""
                CREATE TABLE Category (
                    Id integer @NOT_NULL primary key,
                    Name @NVARCHAR(64) @NOT_NULL,
                    DisplayOrder integer @NOT_NULL,
                    CONSTRAINT UQ_Category_Name UNIQUE (Name)
                )
                """);
        version.tables().add(category);
        var credential = new SchemaItem();
        credential.setName("Credential");
        credential.setSqlText("""
                CREATE TABLE Credential (
                    Id @NVARCHAR(40) @NOT_NULL primary key,
                    CategoryId integer @NOT_NULL,
                    Title @NVARCHAR(128) @NOT_NULL,
                    UserName @NVARCHAR(128) @NULL,
                    Url @NVARCHAR(512) @NULL,
                    Password @NBLOB_TEXT @NULL,
                    Notes @NBLOB_TEXT @NULL,
                    CreatedAt @DATE_TIME @NOT_NULL,
                    UpdatedAt @DATE_TIME @NOT_NULL,
                    FOREIGN KEY (CategoryId) REFERENCES Category(Id)
                )
                """);
        version.tables().add(credential);
        String insert = "insert into Category (Id, Name, DisplayOrder) values ";
        version.statementsAfter().add(insert + "(1, 'Personal', 10)");
        version.statementsAfter().add(insert + "(2, 'Work', 20)");
        version.statementsAfter().add(insert + "(3, 'Finance', 30)");
    }
    /** Returns the schema version. */
    @Override
    public int versionNumber() {
        return 1;
    }
}
