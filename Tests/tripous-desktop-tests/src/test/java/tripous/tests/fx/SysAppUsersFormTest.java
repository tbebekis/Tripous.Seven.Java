/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.tests.fx;

import java.nio.file.Path;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;

import javafx.event.Event;
import javafx.scene.Scene;
import javafx.scene.control.MenuItem;
import javafx.scene.control.Tab;
import javafx.scene.control.TabPane;
import javafx.stage.Stage;
import javafx.stage.Window;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tripous.AppUser;
import tripous.TypeStore;
import tripous.UserContext;
import tripous.UserLevel;
import tripous.data.AppUserAccounts;
import tripous.data.DataModule;
import tripous.data.DataRegistry;
import tripous.data.Db;
import tripous.data.DbConnectionInfo;
import tripous.data.DbSchemas;
import tripous.data.ModuleDef;
import tripous.data.Schemas;
import tripous.data.SystemDefs;
import tripous.data.SystemSchema;
import tripous.desktop.fx.AppFormPagerHandler;
import tripous.desktop.fx.DataFormAction;
import tripous.desktop.fx.DataFormContext;
import tripous.desktop.fx.DataFormState;
import tripous.desktop.fx.DesktopRegistry;
import tripous.desktop.fx.DialogWindow;
import tripous.desktop.fx.FormDef;
import tripous.desktop.fx.MessageBox;
import tripous.desktop.fx.SysAppUsersForm;
import tripous.desktop.fx.SystemFormDefs;

import static org.junit.jupiter.api.Assertions.*;
import static tripous.tests.fx.AccountDialogsTest.click;
import static tripous.tests.fx.AccountDialogsTest.editor;

/** Exercises account administration with a private SQLite system schema and real modal prompts. */
public class SysAppUsersFormTest extends FxTest {
    private final DbConnectionInfo info = new DbConnectionInfo();
    private AppUserAccounts accounts;
    private ModuleDef definition;
    private FormDef registration;
    private DataModule module;
    private Stage host;
    private Probe form;
    private UserContext owner;

    /** Exposes Home items and optionally delays account writes. */
    public static class Probe extends SysAppUsersForm {
        private CompletableFuture<Void> delay;
        private CompletableFuture<Void> pendingRefresh;
        private int writes;
        private int refreshes;

        //  ● Menu
        /** Opens the menu logically without relying on pointer coordinates. */
        MenuItem item(String caption) {
            var menu = btnHome.getContextMenu();
            if (menu == null) {
                return null;
            }
            updateHomeMenuItems();
            return menu.getItems().stream().filter(item -> caption.equals(item.getText())).findFirst().orElse(null);
        }
        /** Checks the profile toolbar restrictions. */
        void checkButtons() {
            assertFalse(btnInsert.isVisible() || btnDelete.isVisible());
            assertTrue(btnInsert.isDisabled() && btnDelete.isDisabled());
        }

        //  ● Operations
        /** Records the call before delegating to SQLite or the delayed result. */
        @Override
        protected CompletionStage<Void> createAccountAsync(String name, String fullName, String password) {
            writes++;
            return delay == null ? super.createAccountAsync(name, fullName, password) : delay;
        }
        /** Allows a reset to finish after disposal. */
        @Override
        protected CompletionStage<Void> resetAccountPasswordAsync(UserContext context, String id, String password) {
            writes++;
            return delay == null ? super.resetAccountPasswordAsync(context, id, password) : delay;
        }
        /** Counts attempted list refreshes, including those after disposal. */
        @Override
        protected CompletionStage<Void> executeRefreshList() {
            refreshes++;
            return pendingRefresh == null ? super.executeRefreshList() : pendingRefresh;
        }
    }

    //  ● Fixture
    /** Registers the profile editor and creates its first account. */
    @BeforeEach
    void prepare(@TempDir Path directory) throws Exception {
        info.setName("Users" + UUID.randomUUID());
        info.setConnectionString("Database=" + directory.resolve("users.db"));
        Db.connections().add(info);
        SystemSchema.register(info.name()).execute();
        accounts = new AppUserAccounts(info);
        owner = new UserContext(accounts.createFirstAdministrator("alex", "Alex", UUID.randomUUID().toString()));
        definition = SystemDefs.registerAppUsersModule(info.name());
        TypeStore.register(Probe.class);
        registration = SystemFormDefs.registerAppUsers(definition).setClassName(Probe.class.getName());
    }
    /** Opens the form in a real pager. */
    private void open(UserContext context) throws Exception {
        module = definition.create(context);
        var opening = DataFormContext.createWithDataSource("SysAppUsers", module);
        onFx(() -> {
            var pager = new TabPane();
            host = new Stage();
            host.setScene(new Scene(pager, 800, 600));
            host.show();
            form = (Probe) new AppFormPagerHandler(pager).showDataForm(opening);
            return null;
        });
        awaitFx(() -> form.formState() == DataFormState.List, "Profile list");
    }
    /** Releases the caller-owned module and all test registrations. */
    @AfterEach
    void cleanup() throws Exception {
        onFx(() -> {
            for (var window : List.copyOf(Window.getWindows())) {
                if (window instanceof MessageBox || window instanceof DialogWindow) {
                    window.hide();
                }
            }
            if (form != null && !form.isDisposed()) {
                form.closeForm();
            }
            if (host != null) {
                host.close();
            }
            return null;
        });
        if (module != null) {
            module.close();
        }
        DesktopRegistry.forms().remove(registration);
        DataRegistry.modules().remove(definition);
        DataRegistry.lookups().remove(DataRegistry.lookups().get("UserLevel"));
        DataRegistry.lookups().remove(DataRegistry.lookups().get("AppUserCulture"));
        Schemas.list().remove(Schemas.find("System", info.name()));
        DbSchemas.remove(info.name());
        Db.connections().remove(info.name());
    }

    //  ● Private methods
    /** Submits the appropriate real modal prompt. */
    private void submit(boolean create, String password) throws Exception {
        onFx(() -> {
            var item = form.item(create ? "Create User" : "Change Password");
            assertFalse(item.isDisable());
            item.fire();
            return null;
        });
        onFx(() -> {
            if (create) {
                editor("Full Name").setText("Staff Member");
                editor("User Name").setText("staff");
            }
            editor(create ? "Password" : "New Password").setText(password);
            editor("Confirm Password").setText(password);
            click(true);
            return null;
        });
    }
    /** Checks duplicate execution, ordinary commands and user tab closure. */
    private void checkBusy(String caption) throws Exception {
        onFx(() -> {
            assertFalse(form.canExecute(DataFormAction.Home));
            form.item(caption).fire();
            assertFalse(Window.getWindows().stream().anyMatch(DialogWindow.class::isInstance));
            assertFalse(form.canExecute(DataFormAction.RefreshList));
            Event.fireEvent(form.parentTabPage(), new Event(Tab.TAB_CLOSE_REQUEST_EVENT));
            assertFalse(form.isDisposed());
            assertEquals(1, form.writes);
            assertTrue(form.isDisabled());
            return null;
        });
    }
    /** Dismisses a service result and waits for the action guard to clear. */
    private void acknowledge(String title) throws Exception {
        awaitFx(() -> Window.getWindows().stream().anyMatch(MessageBox.class::isInstance), "Account message");
        onFx(() -> {
            var box = Window.getWindows().stream().filter(MessageBox.class::isInstance)
                    .map(MessageBox.class::cast).findFirst().orElseThrow();
            assertEquals(title, box.getTitle());
            box.close();
            return null;
        });
        awaitFx(() -> form.canExecute(DataFormAction.Home), "Account actions restored");
    }

    //  ● Administration
    /** Creates a standard user and resets the selected profile through the actual service. */
    @Test
    void managesAccounts() throws Exception {
        open(owner);
        onFx(() -> {
            form.checkButtons();
            assertTrue(form.item("Change Password").isDisable());
            assertFalse(form.canExecute(DataFormAction.Insert));
            assertFalse(form.canExecute(DataFormAction.Delete));
            return null;
        });
        String first = " " + UUID.randomUUID() + " ";
        submit(true, first);
        awaitFx(() -> form.canExecute(DataFormAction.Home), "List reloaded");
        assertEquals(UserLevel.User, accounts.authenticate("staff", first).userLevel());
        String target = onFx(() -> {
            assertEquals(1, form.refreshes);
            assertEquals(2, module.listTable().rows().size());
            form.execute(DataFormAction.Edit).toCompletableFuture().join();
            assertTrue(form.item("Create User").isDisable());
            return (String) form.currentRow().get("UserName");
        });
        String next = " " + UUID.randomUUID() + " ";
        submit(false, next);
        acknowledge("Information");
        assertNotNull(accounts.authenticate(target, next));
        assertEquals(DataFormState.Edit, onFx(form::formState));
    }
    /** The module rejects ordinary users and the form withholds actions from inactive administrators. */
    @Test
    void restrictedAccess() throws Exception {
        var user = new UserContext(AppUser.builder().id("ordinary").userLevel(UserLevel.User).isActive(true).build());
        assertThrows(SecurityException.class, () -> definition.create(user));
        open(new UserContext(AppUser.builder().id("inactive").userLevel(UserLevel.Admin).isActive(false).build()));
        onFx(() -> {
            assertNull(form.item("Create User"));
            assertNull(form.item("Change Password"));
            return null;
        });
    }
    /** Cancelling an active administrator's prompt releases the guard without a write. */
    @Test
    void cancelCreation() throws Exception {
        open(new UserContext(AppUser.builder().id("admin").userLevel(UserLevel.Admin).isActive(true).build()));
        onFx(() -> {
            form.item("Create User").fire();
            return null;
        });
        onFx(() -> {
            click(false);
            assertTrue(form.canExecute(DataFormAction.Home));
            assertEquals(0, form.writes);
            assertEquals(0, form.refreshes);
            return null;
        });
    }
    /** Selects a second tab while keeping the original form alive. */
    private void switchTab() {
        var pager = form.parentTabControl();
        var other = new Tab("Other");
        pager.getTabs().add(other);
        pager.getSelectionModel().select(other);
        assertFalse(form.isSelectedForm());
        assertFalse(form.isDisposed());
    }
    /** A standard command in progress also prevents a new Home action. */
    @Test
    void refreshBeforeCreation() throws Exception {
        open(owner);
        onFx(() -> {
            var create = form.item("Create User");
            form.pendingRefresh = new CompletableFuture<>();
            var refresh = form.execute(DataFormAction.RefreshList).toCompletableFuture();
            assertFalse(refresh.isDone());
            create.fire();
            assertFalse(Window.getWindows().stream().anyMatch(DialogWindow.class::isInstance));
            form.pendingRefresh.complete(null);
            assertTrue(refresh.isDone());
            assertTrue(form.canExecute(DataFormAction.Home));
            return null;
        });
    }
    /** A removed tab cannot refresh even before deferred host cleanup runs. */
    @Test
    void removalDuringCreation() throws Exception {
        open(owner);
        onFx(() -> form.delay = new CompletableFuture<>());
        submit(true, UUID.randomUUID().toString());
        onFx(() -> {
            form.delay.complete(null);
            form.parentTabControl().getTabs().remove(form.parentTabPage());
            return null;
        });
        onFx(() -> {
            assertEquals(0, form.refreshes);
            return null;
        });
    }
    /** A hidden profile list must be invalidated without an immediate query. */
    @Test
    void switchDuringCreation() throws Exception {
        open(owner);
        onFx(() -> form.delay = new CompletableFuture<>());
        submit(true, UUID.randomUUID().toString());
        onFx(() -> {
            assertFalse(form.listIsDirty());
            switchTab();
            return null;
        });
        form.delay.complete(null);
        onFx(() -> {
            assertEquals(0, form.refreshes);
            assertTrue(form.listIsDirty());
            form.item("Create User").fire();
            assertFalse(Window.getWindows().stream().anyMatch(DialogWindow.class::isInstance));
            form.setAsSelectedForm();
            assertTrue(form.canExecute(DataFormAction.List));
            form.execute(DataFormAction.List).toCompletableFuture().join();
            assertFalse(form.listIsDirty());
            return null;
        });
    }
    /** A reset finishing on another tab cannot show a success message there. */
    @Test
    void switchDuringReset() throws Exception {
        open(owner);
        onFx(() -> {
            form.execute(DataFormAction.Edit).toCompletableFuture().join();
            form.delay = new CompletableFuture<>();
            return null;
        });
        submit(false, UUID.randomUUID().toString());
        onFx(() -> {
            switchTab();
            return null;
        });
        form.delay.complete(null);
        onFx(() -> {
            assertFalse(Window.getWindows().stream().anyMatch(MessageBox.class::isInstance));
            assertFalse(form.isDisabled());
            return null;
        });
    }
    /** A failed creation on another tab cannot report an error or dirty the list. */
    @Test
    void switchBeforeFailure() throws Exception {
        open(owner);
        onFx(() -> form.delay = new CompletableFuture<>());
        submit(true, UUID.randomUUID().toString());
        onFx(() -> {
            switchTab();
            return null;
        });
        form.delay.completeExceptionally(new IllegalStateException("Test failure"));
        onFx(() -> {
            assertFalse(Window.getWindows().stream().anyMatch(MessageBox.class::isInstance));
            assertFalse(form.listIsDirty());
            form.setAsSelectedForm();
            assertTrue(form.canExecute(DataFormAction.Home));
            return null;
        });
    }
    /** A failure after host shutdown cannot open an ownerless message. */
    @Test
    void shutdownDuringCreation() throws Exception {
        open(owner);
        onFx(() -> form.delay = new CompletableFuture<>());
        submit(true, UUID.randomUUID().toString());
        onFx(() -> {
            host.close();
            return null;
        });
        form.delay.completeExceptionally(new IllegalStateException("Test failure"));
        onFx(() -> {
            assertFalse(Window.getWindows().stream().anyMatch(MessageBox.class::isInstance));
            assertEquals(0, form.refreshes);
            return null;
        });
    }
    /** A prompt accepted after a programmatic tab change must not submit a reset. */
    @Test
    void switchDuringPrompt() throws Exception {
        open(owner);
        onFx(() -> {
            form.execute(DataFormAction.Edit).toCompletableFuture().join();
            form.delay = new CompletableFuture<>();
            form.item("Change Password").fire();
            return null;
        });
        onFx(() -> {
            String password = UUID.randomUUID().toString();
            editor("New Password").setText(password);
            editor("Confirm Password").setText(password);
            switchTab();
            click(true);
            assertEquals(0, form.writes);
            return null;
        });
    }
    /** A successful creation cannot refresh a disposed list. */
    @Test
    void delayedCreation() throws Exception {
        open(owner);
        onFx(() -> form.delay = new CompletableFuture<>());
        submit(true, UUID.randomUUID().toString());
        onFx(() -> form.closeForm());
        form.delay.complete(null);
        onFx(() -> {
            assertTrue(form.isDisposed());
            assertEquals(0, form.refreshes);
            return null;
        });
    }
    /** A failed creation keeps the list intact and allows retry after acknowledgment. */
    @Test
    void failedCreation() throws Exception {
        open(owner);
        onFx(() -> form.delay = new CompletableFuture<>());
        submit(true, UUID.randomUUID().toString());
        checkBusy("Create User");
        form.delay.completeExceptionally(new IllegalStateException("Test failure"));
        acknowledge("Error");
        assertEquals(0, form.refreshes);
    }
    /** Forced disposal suppresses late reset messages. */
    @Test
    void delayedReset() throws Exception {
        open(owner);
        onFx(() -> {
            form.execute(DataFormAction.Edit).toCompletableFuture().join();
            form.delay = new CompletableFuture<>();
            return null;
        });
        submit(false, UUID.randomUUID().toString());
        checkBusy("Change Password");
        onFx(() -> form.closeForm());
        form.delay.complete(null);
        onFx(() -> {
            assertTrue(form.isDisposed());
            assertFalse(Window.getWindows().stream().anyMatch(MessageBox.class::isInstance));
            return null;
        });
    }
}
