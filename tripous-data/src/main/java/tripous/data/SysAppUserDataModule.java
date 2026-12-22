/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.data;

import tripous.Sys;
import tripous.UserLevel;

import java.sql.SQLException;
import java.util.Objects;

/** Allows administrators to maintain existing user profiles without loading account credentials. */
public class SysAppUserDataModule extends DataModule {
    //  ● Profile policy
    /** Defines the fields shared by the profile editor and the JSON update operation. */
    static boolean isEditableProfileField(String name) {
        return switch (name) {
            case "FullName", "UserLevelId", "CultureCode", "Email", "Phone", "IsActive", "Remarks" -> true;
            default -> false;
        };
    }
    /** Protects account metadata, the bootstrap God account and activation changes. */
    private void checkProfileChanges(DataRow row) {
        for (var col : itemTable().columns()) {
            if (!col.name().equalsIgnoreCase(itemTable().keyField()) && !isEditableProfileField(col.name())
                    && !Objects.equals(row.get(col), row.getOriginal(col))) {
                throw new IllegalStateException("The profile field '" + col.name() + "' cannot be changed.");
            }
        }
        var actor = userContext() == null ? null : userContext().currentUser();
        int originalLevel = (Integer) row.getOriginal(row.findColumn("UserLevelId"));
        int level = (Integer) row.get("UserLevelId");
        var levels = UserLevel.fromMask(level);
        boolean wasActive = Sys.toBoolean(row.getOriginal(row.findColumn("IsActive")));
        boolean active = Sys.toBoolean(row.get("IsActive"));
        if ((originalLevel & UserLevel.God.value()) != 0) {
            if (actor == null || !actor.isGod() || level != originalLevel || !active) {
                throw new SecurityException("The God account must remain active and keep its user level.");
            }
        } else if (levels.contains(UserLevel.God)) {
            throw new SecurityException("God privileges can only be assigned during first run.");
        }
        if (wasActive != active) {
            if (actor == null || !actor.isActive() || !(actor.isGod() || actor.isAdmin())) {
                throw new SecurityException("Only an active administrator or God user can change account activation.");
            }
            String id = (String) row.getOriginal(row.findColumn("Id"));
            if (!active && id.equalsIgnoreCase(actor.id())) {
                throw new SecurityException("You cannot deactivate your own account.");
            }
        }
    }

    //  ● Construction
    /** Creates an uninitialized profile module for TypeStore. */
    public SysAppUserDataModule() {
    }

    //  ● Schema
    /** Keeps credentials out of the explicit profile projection even during schema completion. */
    @Override
    protected void updateTableSchema(ModuleDef definition, SqlStore store) {
    }

    //  ● Profile operations
    /** Account creation belongs to the account service. */
    @Override
    public void checkCanInsert() {
        throw new UnsupportedOperationException("This module only updates existing user profiles.");
    }
    /** Rejects deletion through the profile editor. */
    @Override
    public void checkCanDelete(Object rowId) {
        throw new UnsupportedOperationException("This module only updates existing user profiles.");
    }
    /** Validates local and reconstructed profile changes, including separately tracked deletions. */
    @Override
    public void checkCanCommit(boolean reselect) throws SQLException {
        super.checkCanCommit(reselect);
        if (!itemTable().deletedRows().isEmpty()) {
            throw new UnsupportedOperationException("This module only updates existing user profiles.");
        }
        for (var row : itemTable().rows()) {
            if (row.state() == DataRowState.Added) {
                throw new UnsupportedOperationException("This module only updates existing user profiles.");
            }
            if (row.state() == DataRowState.Modified) {
                checkProfileChanges(row);
            }
        }
    }
    /** Rejects writes through the profile list. */
    @Override
    public void listSave() {
        throw new UnsupportedOperationException("User profiles can only be updated through the item form.");
    }

    //  ● JSON
    /** Reloads the stored account before applying the seven editable values from one modified row. */
    @Override
    public JsonDataModule jsonCommit(JsonDataModule source) throws SQLException {
        validateJsonItemTree(source);
        var packet = source.tables().getFirst();
        if (source.tables().size() != 1 || packet.rows() == null || packet.rows().size() != 1
                || packet.deleted() != null && !packet.deleted().isEmpty()
                || packet.rows().getFirst() == null || packet.rows().getFirst().state() != DataRowState.Modified.value()) {
            throw new IllegalArgumentException("An updated user profile is required.");
        }
        try (var tblProfile = itemTable().clone()) {
            packet.rowsTo(tblProfile);
            var profile = tblProfile.rows().getFirst();
            if (!edit(profile.get("Id"))) {
                throw new IllegalStateException("The selected user profile no longer exists.");
            }
            for (var col : tblProfile.columns()) {
                if (isEditableProfileField(col.name())) {
                    currentRow().set(col.name(), profile.get(col));
                }
            }
            commit(true);
            return new JsonDataModule(this);
        }
    }
}
