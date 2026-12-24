/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.tests.fx;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.TimeUnit;

import javafx.application.Platform;
import javafx.event.Event;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.Tab;
import javafx.scene.control.TabPane;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.stage.Stage;
import javafx.stage.WindowEvent;
import org.junit.jupiter.api.Test;
import tripous.Broadcaster;
import tripous.BroadcasterArgs;
import tripous.TypeStore;
import tripous.UserContext;
import tripous.desktop.fx.AppForm;
import tripous.desktop.fx.FormContext;
import tripous.desktop.fx.FormDisplayMode;
import tripous.desktop.fx.ModalResult;

import static org.junit.jupiter.api.Assertions.*;

/** Exercises a single form opening independently of the workspace and dialog factories. */
public class AppFormTest extends FxTest {
    //  ● Private methods
    /** Sends an unhandled Escape through the form's child control. */
    private static void escape(AppForm form) {
        form.getCenter().fireEvent(new KeyEvent(KeyEvent.KEY_PRESSED, "", "", KeyCode.ESCAPE,
                false, false, false, false));
    }
    /** Opens the registered probe with the requested hosting mode. */
    private static ProbeForm open(FormContext context) {
        var form = (ProbeForm) context.createForm();
        form.setup(context).toCompletableFuture().join();
        return form;
    }

    //  ● Context
    /** Checks stable identifiers, aliases, defaults and one instance per opening. */
    @Test
    void createsFormsAndPreservesOpeningData() throws Exception {
        assertEquals(FormDisplayMode.TabItem, FormDisplayMode.fromValue(0));
        assertEquals(FormDisplayMode.Dialog, FormDisplayMode.fromValue(1));
        assertEquals(ModalResult.None, ModalResult.fromValue(0));
        assertEquals(ModalResult.Ok, ModalResult.fromValue(1));
        assertEquals(ModalResult.Cancel, ModalResult.fromValue(2));
        assertThrows(IllegalArgumentException.class, () -> FormDisplayMode.fromValue(2));
        assertThrows(IllegalArgumentException.class, () -> ModalResult.fromValue(3));
        var context = FormContext.create(ProbeForm.class, FormDisplayMode.TabItem);
        assertEquals(ProbeForm.class.getName(), context.formId());
        assertEquals(context.formId(), context.title());
        assertThrows(IllegalStateException.class, context::createForm);
        onFx(() -> {
            var caller = new Button();
            TypeStore.register("FxProbeAlias", ProbeForm.class);
            var user = new UserContext(null);
            var other = FormContext.create("Second", "fxprobealias", FormDisplayMode.Dialog, caller, 42)
                    .setOptions("Option").setUserContext(user);
            other.params().put("Customer", 12);
            assertEquals(12, other.params().get("customer"));
            assertSame(user, other.userContext());
            assertEquals("Option", other.options());
            assertEquals(42, other.tag());
            assertSame(caller, other.caller());
            assertEquals("Second", other.title());
            assertFalse(other.result());
            assertNull(other.form());
            assertInstanceOf(ProbeForm.class, other.createForm());
            assertSame(other.form(), other.createForm());
            assertNotSame(context.createForm(), other.createForm());
            assertInstanceOf(AppForm.class, FormContext.create("AppForm", FormDisplayMode.TabItem).createForm());
            assertThrows(IllegalStateException.class, () ->
                    FormContext.create("UnknownFormType", FormDisplayMode.Dialog).createForm());
            return null;
        });
    }

    //  ● Tabs and lifecycle
    /** Switching or detaching a tab neither repeats startup nor disconnects the form. */
    @Test
    void startsOnceAndClosesThroughTabRequest() throws Exception {
        onFx(() -> {
            var tab = new Tab();
            var other = new Tab("Other");
            var pager = new TabPane(tab, other);
            var stage = new Stage();
            stage.setScene(new Scene(pager, 420, 230));
            var context = FormContext.create(ProbeForm.class, FormDisplayMode.TabItem)
                    .setParentControl(tab).setTitle("Customers");
            var form = open(context);
            try {
                stage.show();
                assertSame(form, tab.getContent());
                assertEquals("Customers", tab.getText());
                form.setTitleText("Customer 15");
                assertEquals("Customer 15", tab.getText());
                pager.getSelectionModel().select(other);
                assertFalse(form.isSelectedForm());
                tab.setContent(null);
                Broadcaster.send("Probe", null, Map.of("Id", 15));
                tab.setContent(form);
                form.setAsSelectedForm();
                assertTrue(form.isSelectedForm());
                form.setup(context).toCompletableFuture().join();
                assertEquals(List.of("setup", "options", "initialize", "initialized", "start", "message:15"),
                        form.calls);
                assertThrows(IllegalStateException.class, () -> context.setParentControl(other));
                assertThrows(IllegalStateException.class, () -> form.setup(new FormContext()));
                escape(form);
                form.setModalResult(ModalResult.Ok);
                assertEquals(0, form.checks);
                form.setUserClose(false);
                assertFalse(tab.isClosable());
                Event.fireEvent(tab, new Event(Tab.TAB_CLOSE_REQUEST_EVENT));
                assertEquals(0, form.checks);
                form.setUserClose(true);
                Event.fireEvent(tab, new Event(Tab.TAB_CLOSE_REQUEST_EVENT));
                assertEquals(1, form.checks);
                assertTrue(pager.getTabs().contains(tab));
                form.allow = true;
                Event.fireEvent(tab, new Event(Tab.TAB_CLOSE_REQUEST_EVENT));
                assertEquals(2, form.checks);
                assertTrue(form.isDisposed());
                assertNull(tab.getContent());
                assertEquals(List.of(other), pager.getTabs());
                assertEquals(List.of("closing", "closed"), form.calls.subList(6, 8));
                assertFalse(form.closeForm());
                Broadcaster.send("Probe", null);
                assertEquals(8, form.calls.size());
                assertThrows(IllegalStateException.class, () -> form.setup(context));
            } finally {
                form.allow = true;
                form.closeForm();
                stage.close();
            }
            return null;
        });
    }

    //  ● Modal results
    /** A veto leaves both results untouched and allows retrying the same outcome. */
    @Test
    void retriesVetoedResult() throws Exception {
        onFx(() -> {
            for (var result : List.of(ModalResult.Ok, ModalResult.Cancel)) {
                var stage = new Stage();
                var context = FormContext.create(ProbeForm.class, FormDisplayMode.Dialog)
                        .setParentControl(stage).setTitle("Choose").setResultData("Original");
                var form = open(context);
                try {
                    stage.show();
                    assertEquals("Choose", stage.getTitle());
                    assertSame(form, stage.getScene().getRoot());
                    if (result == ModalResult.Ok) {
                        form.setModalResult(result);
                    } else {
                        escape(form);
                    }
                    assertTrue(stage.isShowing());
                    assertEquals(1, form.checks);
                    assertEquals(List.of(result), form.requests);
                    assertEquals(ModalResult.None, form.pendingResult());
                    assertEquals(ModalResult.None, form.modalResult());
                    assertEquals(ModalResult.None, context.modalResult());
                    assertEquals("Original", context.resultData());
                    assertEquals(5, form.calls.size());
                    form.allow = true;
                    if (result == ModalResult.Ok) {
                        form.setModalResult(result);
                    } else {
                        escape(form);
                    }
                    assertFalse(stage.isShowing());
                    assertEquals(2, form.checks);
                    assertEquals(List.of(result, result), form.requests);
                    assertEquals(ModalResult.None, form.pendingResult());
                    assertEquals(result, form.modalResult());
                    assertEquals(result == ModalResult.Ok, context.result());
                    assertEquals(result.name(), context.resultData());
                    assertEquals(List.of("pass", "closing", "closed"), form.calls.subList(5, 8));
                } finally {
                    form.allow = true;
                    form.closeForm();
                    stage.close();
                }
            }
            return null;
        });
    }
    /** A vetoed OK cannot leak into a later direct close or cancellation. */
    @Test
    void distinguishesCancelAndDirectClose() throws Exception {
        onFx(() -> {
            for (var next : List.of(ModalResult.None, ModalResult.Cancel)) {
                var context = FormContext.create(ProbeForm.class, FormDisplayMode.Dialog).setResultData("Old");
                var form = open(context);
                try {
                    form.setModalResult(ModalResult.None);
                    assertTrue(form.requests.isEmpty());
                    form.setModalResult(ModalResult.Ok);
                    assertEquals("Old", context.resultData());
                    form.allow = true;
                    if (next == ModalResult.None) {
                        assertTrue(form.closeForm());
                    } else {
                        escape(form);
                    }
                    assertEquals(List.of(ModalResult.Ok, next), form.requests);
                    assertEquals(2, form.checks);
                    assertEquals(next, context.modalResult());
                    assertEquals(next == ModalResult.None ? "Old" : "Cancel", context.resultData());
                    assertEquals(ModalResult.None, form.pendingResult());
                } finally {
                    form.allow = true;
                    form.closeForm();
                }
            }
            return null;
        });
    }
    /** A failed validation clears the pending value and permits an identical retry. */
    @Test
    void clearsPendingResultAfterException() throws Exception {
        onFx(() -> {
            var context = FormContext.create(ProbeForm.class, FormDisplayMode.Dialog).setResultData("Old");
            var form = open(context);
            try {
                form.failCheck = true;
                assertThrows(IllegalStateException.class, () -> form.setModalResult(ModalResult.Ok));
                assertEquals(ModalResult.None, form.pendingResult());
                assertEquals(ModalResult.None, context.modalResult());
                assertEquals("Old", context.resultData());
                assertFalse(form.isDisposed());
                form.failCheck = false;
                form.allow = true;
                form.setModalResult(ModalResult.Ok);
                assertEquals(List.of(ModalResult.Ok, ModalResult.Ok), form.requests);
                assertEquals(2, form.checks);
                assertTrue(context.result());
                assertEquals("Ok", context.resultData());
            } finally {
                form.failCheck = false;
                form.allow = true;
                form.closeForm();
            }
            return null;
        });
    }
    /** A native window close follows the same cancellation path as Escape. */
    @Test
    void checksWindowClose() throws Exception {
        onFx(() -> {
            var stage = new Stage();
            var context = FormContext.create(ProbeForm.class, FormDisplayMode.Dialog).setParentControl(stage);
            var form = open(context);
            try {
                stage.show();
                stage.fireEvent(new WindowEvent(stage, WindowEvent.WINDOW_CLOSE_REQUEST));
                assertTrue(stage.isShowing());
                assertFalse(form.isDisposed());
                form.allow = true;
                stage.fireEvent(new WindowEvent(stage, WindowEvent.WINDOW_CLOSE_REQUEST));
                assertEquals(ModalResult.Cancel, context.modalResult());
                assertEquals(List.of(ModalResult.Cancel, ModalResult.Cancel), form.requests);
                assertEquals(2, form.checks);
                assertFalse(stage.isShowing());
            } finally {
                form.allow = true;
                form.closeForm();
                stage.close();
            }
            return null;
        });
    }

    //  ● Asynchronous delivery
    /** Background startup and broadcaster callbacks return to the application thread. */
    @Test
    void completesAndDeliversOnFxThread() throws Exception {
        var form = onFx(ProbeForm::new);
        var pending = new CompletableFuture<Void>();
        var context = FormContext.create(ProbeForm.class, FormDisplayMode.TabItem);
        try {
            var done = onFx(() -> {
                form.pending = pending;
                return form.setup(context).thenApply(ignored -> Platform.isFxApplicationThread()).toCompletableFuture();
            });
            assertFalse(done.isDone());
            pending.complete(null);
            assertTrue(done.get(5, TimeUnit.SECONDS));
            Broadcaster.send("Probe", null, Map.of("Id", 11));
            Broadcaster.post("Probe", null, Map.of("Id", 12));
            awaitFx(() -> form.calls.containsAll(List.of("message:11", "message:12")), "Missing FX delivery");
            onFx(() -> {
                var worker = Thread.startVirtualThread(() -> Broadcaster.send("Probe", null, Map.of("Id", 13)));
                worker.join();
                form.allow = true;
                form.closeForm();
                return null;
            });
            assertFalse(onFx(() -> form.calls.contains("message:13")));
        } finally {
            onFx(() -> {
                form.allow = true;
                form.closeForm();
                return null;
            });
        }
    }
    /** Setup failure removes an empty host, and closing during initialization skips startup. */
    @Test
    void stopsIncompleteInitialization() throws Exception {
        onFx(() -> {
            var tab = new Tab();
            var pager = new TabPane(tab);
            var context = new FormContext().setTitle("Failure").setParentControl(tab);
            var failed = new AppForm() {
                //  ● Initialization
                /** Fails before content is attached. */
                @Override
                protected void setup() {
                    throw new IllegalStateException("Setup failed");
                }
            };
            var result = failed.setup(context).toCompletableFuture();
            assertEquals("Setup failed", assertThrows(CompletionException.class, result::join).getCause().getMessage());
            assertTrue(failed.isDisposed());
            assertTrue(pager.getTabs().isEmpty());
            var early = new AppForm() {
                //  ● Initialization
                /** Closes the form before the asynchronous hook. */
                @Override
                protected void formInitialize() {
                    closeForm();
                }
                /** Fails the test if initialization proceeds after closure. */
                @Override
                protected CompletionStage<Void> start() {
                    return fail("Closed form cannot start");
                }
            };
            assertTrue(early.setup(new FormContext()).toCompletableFuture().isCompletedExceptionally());
            assertTrue(early.isDisposed());
            assertFalse(early.isFormInitialized());
            return null;
        });
    }
    /** A hidden tab keeps one registration through switches, temporary removal and a veto. */
    @Test
    void keepsSubscriptionUntilFinalClosure() throws Exception {
        onFx(() -> {
            var tab = new Tab();
            var other = new Tab("Other");
            var pager = new TabPane(tab, other);
            var stage = new Stage();
            stage.setScene(new Scene(pager, 420, 230));
            var context = FormContext.create(ProbeForm.class, FormDisplayMode.TabItem).setParentControl(tab);
            var form = open(context);
            try {
                stage.show();
                form.setup(context).toCompletableFuture().join();
                form.calls.clear();
                for (int i = 0; i < 3; i++) {
                    pager.getSelectionModel().select(other);
                    Broadcaster.send("DataModule.Saved", null, Map.of("ModuleName", "Sales", "Id", i));
                    pager.getSelectionModel().select(tab);
                }
                tab.setContent(null);
                Broadcaster.send("Probe", null, Map.of("Id", 3));
                tab.setContent(form);
                assertFalse(form.closeForm());
                Broadcaster.send("Probe", null, Map.of("Id", 4));
                assertEquals(List.of("message:0", "message:1", "message:2", "message:3", "message:4"), form.calls);
                assertEquals(1, form.registrations);
                assertEquals(0, form.removals);
                form.allow = true;
                assertTrue(form.closeForm());
                assertFalse(form.closeForm());
                assertEquals(1, form.removals);
                Broadcaster.send("Probe", null, Map.of("Id", 5));
                assertEquals("closed", form.calls.getLast());
            } finally {
                form.allow = true;
                form.closeForm();
                stage.close();
            }
            return null;
        });
    }
    /** A failing override must not leave the default listener or its host attached. */
    @Test
    void releasesListenerDespiteCleanupFailure() throws Exception {
        onFx(() -> {
            var tab = new Tab();
            var pager = new TabPane(tab);
            var context = FormContext.create(AppForm.class, FormDisplayMode.TabItem).setParentControl(tab);
            var failure = new IllegalStateException("Cleanup failed");
            var form = new AppForm() {
                private int deliveries;

                //  ● Subscriptions
                /** Counts raw calls before the disposed guard. */
                @Override
                public void processBroadcasterMessage(BroadcasterArgs args) {
                    deliveries++;
                }
                /** Simulates an override that fails before calling the base hook. */
                @Override
                protected void unregisterBroadcaster() {
                    throw failure;
                }
            };
            try {
                form.setup(context).toCompletableFuture().join();
                Broadcaster.send("Probe", null);
                assertEquals(1, form.deliveries);
                assertSame(failure, assertThrows(IllegalStateException.class, form::closeForm));
                assertTrue(pager.getTabs().isEmpty());
                Broadcaster.send("Probe", null);
                assertEquals(1, form.deliveries);
            } finally {
                Broadcaster.remove(form);
            }
            return null;
        });
    }
    /** A failed startup releases the host and a late completion cannot reopen a closed form. */
    @Test
    void endsFailedAndAbandonedOpenings() throws Exception {
        onFx(() -> {
            for (boolean fail : List.of(true, false)) {
                var tab = new Tab();
                var pager = new TabPane(tab);
                var context = FormContext.create(ProbeForm.class, FormDisplayMode.TabItem).setParentControl(tab);
                var form = (ProbeForm) context.createForm();
                form.pending = new CompletableFuture<>();
                var result = form.setup(context).toCompletableFuture();
                if (fail) {
                    var error = new IllegalStateException("Start failed");
                    form.pending.completeExceptionally(error);
                    assertSame(error, assertThrows(CompletionException.class, result::join).getCause());
                } else {
                    form.allow = true;
                    assertTrue(form.closeForm());
                    form.pending.complete(null);
                    assertTrue(result.isCompletedExceptionally());
                }
                assertTrue(form.isDisposed());
                assertTrue(pager.getTabs().isEmpty());
                assertEquals("closed", form.calls.getLast());
                assertEquals(1, form.registrations);
                assertEquals(1, form.removals);
            }
            return null;
        });
    }

    /** Records hooks and exposes a controlled startup completion. */
    public static class ProbeForm extends AppForm {
        private final List<String> calls = new ArrayList<>();
        private CompletableFuture<Void> pending = CompletableFuture.completedFuture(null);
        private final List<ModalResult> requests = new ArrayList<>();
        private boolean failCheck;
        private boolean allow;
        private int checks;
        private int registrations;
        private int removals;

        //  ● Construction
        /** Allows creation by TypeStore. */
        public ProbeForm() {
            setCenter(new Button());
        }

        //  ● Lifecycle
        /** Records context setup before initialization. */
        @Override
        protected void setup() {
            assertNotNull(context());
            calls.add("setup");
        }
        /** Records option processing. */
        @Override
        protected void processFormOptions() {
            assertTrue(isSetupDone());
            calls.add("options");
        }
        /** Records control initialization. */
        @Override
        protected void formInitialize() {
            assertFalse(isFormInitialized());
            calls.add("initialize");
        }
        /** Records completed initialization. */
        @Override
        protected void formInitialized() {
            assertTrue(isFormInitialized());
            calls.add("initialized");
        }
        /** Returns the test's startup stage. */
        @Override
        protected CompletionStage<Void> start() {
            calls.add("start");
            return pending;
        }
        /** Counts registration requests independently of actual deliveries. */
        @Override
        protected void registerBroadcaster() {
            registrations++;
            super.registerBroadcaster();
        }
        /** Counts final cleanup requests. */
        @Override
        protected void unregisterBroadcaster() {
            removals++;
            super.unregisterBroadcaster();
        }
        /** Records notifications delivered on the correct thread. */
        @Override
        protected void handleBroadcasterEvent(String eventName, Map<String, Object> args) {
            assertTrue(Platform.isFxApplicationThread());
            calls.add("message:" + args.get("Id"));
        }
        /** Exposes the protected user close policy for testing. */
        void setUserClose(boolean value) {
            setClosableByUser(value);
        }
        /** Exposes the pending result to the test after each request. */
        ModalResult pendingResult() {
            return pendingModalResult();
        }
        /** Records requests reaching the overridable close path, excluding the closing hook's nested call. */
        @Override
        public boolean closeForm() {
            if (!isClosing() && !isDisposed()) {
                requests.add(pendingModalResult());
            }
            return super.closeForm();
        }
        /** Confirms that validation can see only the pending outcome. */
        @Override
        public boolean canCloseForm() {
            checks++;
            assertEquals(requests.getLast(), pendingModalResult());
            assertEquals(ModalResult.None, modalResult());
            assertEquals(ModalResult.None, context().modalResult());
            if (failCheck) {
                throw new IllegalStateException("Validation failed");
            }
            return allow;
        }
        /** Supplies the outcome after permission is granted. */
        @Override
        protected void passResultBack() {
            assertEquals(pendingModalResult(), modalResult());
            assertEquals(pendingModalResult(), context().modalResult());
            calls.add("pass");
            context().setResultData(modalResult().name());
        }
        /** Ensures nested close requests cannot repeat the check. */
        @Override
        protected void closing() {
            assertTrue(isClosing());
            assertFalse(closeForm());
            calls.add("closing");
        }
        /** Records final cleanup. */
        @Override
        protected void closed() {
            assertFalse(isClosing());
            calls.add("closed");
        }
    }
}
