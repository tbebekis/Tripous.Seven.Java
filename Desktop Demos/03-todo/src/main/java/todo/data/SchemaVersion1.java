/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package todo.data;

import tripous.data.SchemaItem;
import tripous.data.SchemaVersion;
import tripous.data.SchemaVersionDef;

/** Creates the status lookup and the task table. */
public class SchemaVersion1 extends SchemaVersionDef {
    //  ● Schema registration
    /** Defines completion once per status and seeds the lookup after both tables exist. */
    @Override
    protected void registerInternal(SchemaVersion version) {
        var status = new SchemaItem();
        status.setName("TodoStatus");
        status.setSqlText("""
                CREATE TABLE TodoStatus (
                    Id integer @NOT_NULL primary key,
                    Name @NVARCHAR(64) @NOT_NULL,
                    DisplayOrder integer @NOT_NULL,
                    IsDone @BOOL @NOT_NULL
                )
                """);
        version.tables().add(status);
        var task = new SchemaItem();
        task.setName("TodoTask");
        task.setSqlText("""
                CREATE TABLE TodoTask (
                    Id @NVARCHAR(40) @NOT_NULL primary key,
                    Title @NVARCHAR(128) @NOT_NULL,
                    Description @NVARCHAR(4000),
                    TodoStatusId integer @NOT_NULL,
                    DueDate @DATE @NULL,
                    CompletedAt @DATE_TIME @NULL,
                    Priority integer @NOT_NULL,
                    CreatedAt @DATE_TIME @NOT_NULL,
                    UpdatedAt @DATE_TIME @NOT_NULL,
                    FOREIGN KEY (TodoStatusId) REFERENCES TodoStatus(Id)
                )
                """);
        version.tables().add(task);
        String insert = "insert into TodoStatus (Id, Name, DisplayOrder, IsDone) values ";
        version.statementsAfter().add(insert + "(1, 'Open', 10, 0)");
        version.statementsAfter().add(insert + "(2, 'In Progress', 20, 0)");
        version.statementsAfter().add(insert + "(3, 'Waiting', 30, 0)");
        version.statementsAfter().add(insert + "(4, 'Done', 40, 1)");
    }
    /** Returns the schema version. */
    @Override
    public int versionNumber() {
        return 1;
    }
}
