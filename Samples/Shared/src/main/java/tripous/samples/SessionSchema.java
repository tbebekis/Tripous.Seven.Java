/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.samples;

import tripous.data.*;

/** Registers web sessions and data protection keys. */
public final class SessionSchema {
    //  ● Construction
    /** Prevents instantiation. */
    private SessionSchema() {
    }

    //  ● Schema registration
    /** Adds the session tables and indexes to the host application's schema version. */
    public static void registerSessionTables(SchemaVersion version) {
        String users = DbConfig.sysAppUserTableName();
        DataTableDef.validateIdentifier(users);
        var tblAppUserSession = new SchemaItem();
        tblAppUserSession.setName("AppUserSession");
        tblAppUserSession.setSqlText("""
                CREATE TABLE AppUserSession (
                   Id @NVARCHAR(40) @NOT_NULL primary key,
                   AppUserId @NVARCHAR(40) @NOT_NULL,
                   CreatedAt @DATE_TIME @NOT_NULL,
                   ExpiresAt @DATE_TIME @NOT_NULL,
                   RevokedAt @DATE_TIME @NULL,
                   RefreshTokenVersion @INT64 @NOT_NULL,
                   CONSTRAINT FK_AppUserSession_AppUser
                      FOREIGN KEY (AppUserId) REFERENCES %s (Id)
                )
                """.formatted(users));
        version.tables().add(tblAppUserSession);
        var tblDataProtectionKey = new SchemaItem();
        tblDataProtectionKey.setName("DataProtectionKey");
        tblDataProtectionKey.setSqlText("""
                CREATE TABLE DataProtectionKey (
                   Id @NVARCHAR(40) @NOT_NULL primary key,
                   FriendlyName @NVARCHAR(256) @NOT_NULL,
                   Xml @NBLOB_TEXT @NOT_NULL
                )
                """);
        version.tables().add(tblDataProtectionKey);
        version.statementsAfter().add("CREATE INDEX IX_AppUserSession_AppUserId ON AppUserSession (AppUserId)");
        version.statementsAfter().add("CREATE INDEX IX_AppUserSession_ExpiresAt ON AppUserSession (ExpiresAt)");
        version.statementsAfter().add("CREATE INDEX IX_AppUserSession_RevokedAt ON AppUserSession (RevokedAt)");
    }
}
