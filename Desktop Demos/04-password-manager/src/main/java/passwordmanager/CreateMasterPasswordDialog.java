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

import javafx.fxml.FXML;
import javafx.scene.control.PasswordField;
import javafx.stage.Stage;
import passwordmanager.services.VaultService;

/** Create the master password that unlocks this vault. */
public class CreateMasterPasswordDialog extends VaultDialog {
    @FXML private PasswordField edtConfirm;

    //  ● Construction
    /** Associates this dialog with the startup window. */
    public CreateMasterPasswordDialog(Stage owner) {
        super(owner, "Create Master Password");
    }

    //  ● Password
    /** Compares the exact input before starting the background work. */
    @Override
    boolean matches(String password) {
        return password.equals(edtConfirm.getText());
    }
    /** Clears the second editor when the dialog closes. */
    @Override
    void clearConfirmation() {
        edtConfirm.clear();
    }
    /** Delegates password handling to the vault service. */
    @Override
    boolean verify(String password) throws SQLException {
        VaultService.createMasterPassword(password);
        return true;
    }
    /** Reports success only after the vault is unlocked. */
    public static CompletionStage<Boolean> showModal(Stage owner) {
        return new CreateMasterPasswordDialog(owner).open();
    }
}
