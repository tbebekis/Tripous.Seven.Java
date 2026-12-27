/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.desktop.fx;

import java.sql.SQLException;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.CompletionStage;
import java.util.function.Supplier;

import javafx.application.Platform;
import javafx.scene.Node;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.MenuItem;
import tripous.Texts;
import tripous.UserContext;
import tripous.data.AppUserAccounts;
import tripous.data.Db;

/** Edits application profiles and delegates account administration to AppUserAccounts. */
public class SysAppUsersForm extends DataForm {
    private MenuItem mnuChangePassword;
    private MenuItem mnuCreateUser;

    //  ● Private methods
    /** Checks the host, selected tab and ancestor visibility after asynchronous work. */
    private boolean isAccountFormActive() {
        if (isDisposed() || isClosing() || getScene() == null || getScene().getWindow() == null
                || !getScene().getWindow().isShowing()) {
            return false;
        }
        var tab = parentTabPage();
        if (tab != null && (tab.getTabPane() == null || !tab.isSelected() || tab.getContent() != this)) {
            return false;
        }
        for (Node node = this; node != null; node = node.getParent()) {
            if (!node.isVisible()) {
                return false;
            }
        }
        return true;
    }
    /** Checks the live form and actor again when a menu item is invoked. */
    private boolean available(DataFormState state) {
        return isAccountFormActive() && formState() == state && canManageAccounts()
                && (state != DataFormState.Edit || currentRow() != null);
    }
    /** Keeps the form guarded through the prompt, service call and any message. */
    private void executeAccountAction(DataFormState state, Supplier<CompletionStage<Void>> action) {
        if (!available(state)) {
            return;
        }
        DesktopExceptionHandler.observe(runHomeAction(() -> CompletableFuture.completedStage(null)
                .thenCompose(ignored -> action.get()).exceptionallyComposeAsync(failure -> {
                    if (!isAccountFormActive()) {
                        return CompletableFuture.completedStage(null);
                    }
                    var cause = failure instanceof CompletionException ? failure.getCause() : failure;
                    return MessageBox.error(cause.getMessage(), this);
                }, Platform::runLater)));
    }
    /** Creates a standard user and reloads the list only after successful creation. */
    private CompletionStage<Void> createAccount() {
        return FirstRunDialog.showModal(this, true).thenCompose(data -> {
            try {
                if (!data.result() || !available(DataFormState.List)) {
                    return CompletableFuture.completedStage(null);
                }
                return createAccountAsync(data.userName(), data.fullName(), data.password())
                        .thenComposeAsync(ignored -> {
                            if (isAccountFormActive() && isInListState()) {
                                return executeRefreshList();
                            }
                            invalidateList();
                            return CompletableFuture.completedStage(null);
                        }, Platform::runLater);
            } finally {
                data.setPassword(null);
            }
        });
    }
    /** Captures the selected profile before prompting so a reset cannot target a different row. */
    private CompletionStage<Void> changePassword() {
        var row = currentRow();
        String id = (String) row.get("Id");
        String userName = (String) row.get("UserName");
        var context = module() == null ? dataFormContext().userContext() : module().userContext();
        return ChangePasswordDialog.showModal(userName, this, false).thenCompose(dialog -> {
            if (!dialog.result() || !available(DataFormState.Edit) || currentRow() != row
                    || !Objects.equals(id, row.get("Id"))) {
                return CompletableFuture.completedStage(null);
            }
            return resetAccountPasswordAsync(context, id, dialog.newPassword())
                    .thenComposeAsync(ignored -> available(DataFormState.Edit) && currentRow() == row
                            && Objects.equals(id, row.get("Id"))
                            ? MessageBox.info(Texts.L("Password changed."), this)
                            : CompletableFuture.completedStage(null), Platform::runLater);
        });
    }

    //  ● Construction
    /** Creates an unbound user profile editor. */
    public SysAppUsersForm() {
    }

    //  ● Account administration
    /** Requires an active administrator or God user on a local module. */
    protected boolean canManageAccounts() {
        var context = module() == null ? null : module().userContext();
        var actor = context == null ? null : context.currentUser();
        return actor != null && actor.isActive() && (actor.isAdmin() || actor.isGod());
    }
    /** Captures the form connection and actor before leaving the JavaFX thread. */
    protected CompletionStage<Void> createAccountAsync(String userName, String fullName, String password) {
        var accounts = new AppUserAccounts(Db.getConnectionInfo(moduleDef().connectionName()));
        var context = module().userContext();
        return CompletableFuture.runAsync(() -> {
            try {
                accounts.createUser(context, userName, fullName, password);
            } catch (SQLException failure) {
                throw new CompletionException(failure);
            }
        });
    }
    /** Resets the selected account password off the JavaFX thread. */
    protected CompletionStage<Void> resetAccountPasswordAsync(UserContext context, String userId, String password) {
        var accounts = new AppUserAccounts(Db.getConnectionInfo(moduleDef().connectionName()));
        return CompletableFuture.runAsync(() -> {
            try {
                accounts.resetPassword(context, userId, password);
            } catch (SQLException failure) {
                throw new CompletionException(failure);
            }
        });
    }

    //  ● Home menu
    /** Preserves existing Home commands and adds administration for eligible actors. */
    @Override
    protected ContextMenu createHomeMenu() {
        var menu = super.createHomeMenu();
        if (canManageAccounts()) {
            if (menu == null) {
                menu = new ContextMenu();
            }
            mnuChangePassword = MenuExtensions.addMenuItem(menu.getItems(), Texts.L("Change Password"),
                    () -> executeAccountAction(DataFormState.Edit, this::changePassword));
            mnuCreateUser = MenuExtensions.addMenuItem(menu.getItems(), Texts.L("Create User"),
                    () -> executeAccountAction(DataFormState.List, this::createAccount));
        }
        return menu;
    }
    /** Enables only the operation appropriate to the current page. */
    @Override
    protected void updateHomeMenuItems() {
        super.updateHomeMenuItems();
        if (mnuCreateUser != null) {
            mnuChangePassword.setDisable(!available(DataFormState.Edit));
            mnuCreateUser.setDisable(!available(DataFormState.List));
        }
    }

    //  ● Profile commands
    /** Blocks ordinary insert and delete commands, including startup requests. */
    @Override
    protected boolean supportsAction(DataFormAction action) {
        return action != DataFormAction.Insert && action != DataFormAction.Delete && super.supportsAction(action);
    }
    /** Removes the unsupported buttons from the toolbar layout. */
    @Override
    protected void enableCommands() {
        super.enableCommands();
        btnInsert.setVisible(false);
        btnInsert.setManaged(false);
        btnDelete.setVisible(false);
        btnDelete.setManaged(false);
    }
}
