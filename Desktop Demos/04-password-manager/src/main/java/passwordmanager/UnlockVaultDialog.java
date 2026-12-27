/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package passwordmanager;

import java.sql.SQLException;
import java.util.concurrent.CompletionStage;

import javafx.stage.Stage;
import passwordmanager.services.VaultService;

/** Enter the master password to unlock the vault. */
public class UnlockVaultDialog extends VaultDialog {
    //  ● Construction
    /** Associates this dialog with the startup window. */
    public UnlockVaultDialog(Stage owner) {
        super(owner, "Unlock Vault");
    }

    //  ● Password
    /** Delegates password handling to the vault service. */
    @Override
    boolean verify(String password) throws SQLException {
        return VaultService.unlock(password);
    }
    /** Reports success only after the vault is unlocked. */
    public static CompletionStage<Boolean> showModal(Stage owner) {
        return new UnlockVaultDialog(owner).open();
    }
}
