/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.tests.fx;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.TimeUnit;

import javafx.application.Platform;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.stage.Modality;
import javafx.stage.Stage;
import javafx.stage.WindowEvent;
import org.junit.jupiter.api.Test;
import tripous.desktop.fx.AppForm;
import tripous.desktop.fx.AppFormDialog;
import tripous.desktop.fx.FormContext;
import tripous.desktop.fx.FormDisplayMode;
import tripous.desktop.fx.ModalResult;

import static org.junit.jupiter.api.Assertions.*;

/** Exercises modal windows with live JavaFX stages. */
public class AppFormDialogTest extends FxTest {
    //  ● Private methods
    /** Requests an opening with no explicit owner. */
    private static FormContext request() {
        return FormContext.create(Probe.class, FormDisplayMode.TabItem);
    }

    //  ● Ownership and initialization
    /** The caller's window owns the dialog and callbacks see the fully closed form. */
    @Test
    void opensOverCallerAndWaitsForAcceptedClosure() throws Exception {
        onFx(() -> {
            var owner = new Stage();
            var button = new Button();
            owner.setScene(new Scene(button, 600, 400));
            owner.show();
            try {
                var context = FormContext.create(Probe.class, FormDisplayMode.TabItem, button).setTitle("Orders");
                var result = AppFormDialog.showModal(context).toCompletableFuture();
                var dialog = assertInstanceOf(AppFormDialog.class, context.parentControl());
                var form = (Probe) context.form();
                assertSame(context, dialog.context());
                assertEquals(FormDisplayMode.Dialog, context.displayMode());
                assertSame(owner, dialog.ownerWindow());
                assertEquals(Modality.WINDOW_MODAL, dialog.getModality());
                assertEquals("Orders", dialog.getTitle());
                assertEquals(960, dialog.getWidth(), 2);
                assertEquals(640, dialog.getHeight(), 2);
                assertEquals(800, dialog.getMinWidth());
                assertEquals(500, dialog.getMinHeight());
                assertSame(form, dialog.getScene().getRoot());
                assertTrue(dialog.isShowing());
                var after = result.thenApply(value -> form.closedCount == 1 && !dialog.isShowing());
                form.allow = false;
                form.setModalResult(ModalResult.Ok);
                assertFalse(result.isDone());
                assertEquals(ModalResult.None, context.modalResult());
                assertNull(context.resultData());
                assertTrue(dialog.isShowing());
                form.allow = true;
                form.setModalResult(ModalResult.Ok);
                assertTrue(after.getNow(false));
                assertSame(context, result.getNow(null));
                assertEquals(ModalResult.Ok, context.modalResult());
                assertEquals("Saved", context.resultData());
                assertEquals(2, form.checks);
            } finally {
                owner.close();
            }
            return null;
        });
    }
    /** A stage without an explicit caller uses the focused window if available. */
    @Test
    void fallsBackToFocusedStage() throws Exception {
        var owner = onFx(() -> {
            var stage = new Stage();
            stage.setScene(new Scene(new Button(), 300, 240));
            stage.show();
            stage.requestFocus();
            return stage;
        });
        try {
            awaitFx(owner::isFocused, "Owner stage did not gain focus");
            onFx(() -> {
                var context = request();
                var result = AppFormDialog.showModal(context).toCompletableFuture();
                assertSame(owner, context.form().parentWindow().getOwner());
                context.form().closeForm();
                assertSame(context, result.getNow(null));
                assertEquals(ModalResult.None, context.modalResult());
                return null;
            });
        } finally {
            onFx(() -> {
                owner.close();
                return null;
            });
        }
    }
    /** The initialization hook is called once even if the same stage is shown twice. */
    @Test
    void initializesWindowOnce() throws Exception {
        onFx(() -> {
            var dialog = new AppFormDialog() {
                int calls;

                //  ● Initialization
                /** Records the first opening. */
                @Override
                protected void windowInitialize() {
                    calls++;
                }
            };
            try {
                dialog.setScene(new Scene(new Button(), 200, 150));
                dialog.show();
                dialog.hide();
                dialog.show();
                assertEquals(1, dialog.calls);
            } finally {
                dialog.close();
            }
            return null;
        });
    }

    //  ● Results and startup
    /** Escape and native close both follow D-0012 while startup is pending. */
    @Test
    void cancelsWithoutAnOwner() throws Exception {
        onFx(() -> {
            for (boolean escape : new boolean[]{ true, false }) {
                var pending = new CompletableFuture<Void>();
                var context = request().setOptions(pending);
                var result = AppFormDialog.showModal(context).toCompletableFuture();
                var form = (Probe) context.form();
                var dialog = form.parentWindow();
                try {
                    assertNull(dialog.getOwner());
                    assertEquals(Modality.APPLICATION_MODAL, dialog.getModality());
                    if (escape) {
                        form.fireEvent(new KeyEvent(KeyEvent.KEY_PRESSED, "", "", KeyCode.ESCAPE,
                                false, false, false, false));
                    } else {
                        dialog.fireEvent(new WindowEvent(dialog, WindowEvent.WINDOW_CLOSE_REQUEST));
                    }
                    assertSame(context, result.getNow(null));
                    assertEquals(ModalResult.Cancel, context.modalResult());
                    assertEquals(1, form.checks);
                    pending.completeExceptionally(new IllegalArgumentException());
                    assertFalse(dialog.isShowing());
                    assertTrue(form.closedCount == 1);
                } finally {
                    dialog.hide();
                }
            }
            return null;
        });
    }
    /** Failed creation, immediate failure and early closure never show an orphan window. */
    @Test
    void handlesOpeningsThatEndBeforeShow() throws Exception {
        onFx(() -> {
            var unknown = FormContext.create("UnknownDialogProbe", FormDisplayMode.Dialog);
            assertTrue(AppFormDialog.showModal(unknown).toCompletableFuture().isCompletedExceptionally());
            var error = new IllegalStateException("Start failed");
            var failed = request().setOptions(CompletableFuture.failedFuture(error));
            var failure = AppFormDialog.showModal(failed).toCompletableFuture();
            assertTrue(failure.isCompletedExceptionally());
            assertSame(error, assertThrows(CompletionException.class, failure::join).getCause());
            assertTrue(failed.form().isDisposed());
            assertFalse(failed.form().parentWindow().isShowing());
            var early = request().setOptions(ModalResult.Cancel);
            assertSame(early, AppFormDialog.showModal(early).toCompletableFuture().getNow(null));
            assertEquals(ModalResult.Cancel, early.modalResult());
            assertFalse(early.form().parentWindow().isShowing());
            return null;
        });
    }
    /** A background failure reaches the caller after JavaFX cleanup. */
    @Test
    void propagatesLateFailure() throws Exception {
        var pending = new CompletableFuture<Void>();
        var context = request().setOptions(pending);
        var result = onFx(() -> AppFormDialog.showModal(context).toCompletableFuture());
        var failure = new IllegalArgumentException("Background failure");
        var observed = result.handle((value, error) -> Platform.isFxApplicationThread()
                && context.form().isDisposed() && !context.form().parentWindow().isShowing());
        pending.completeExceptionally(failure);
        assertTrue(observed.get(5, TimeUnit.SECONDS));
        assertSame(failure, assertThrows(CompletionException.class, result::join).getCause());
    }
    /** Forced hiding cannot leave the form subscribed or its result pending. */
    @Test
    void releasesExternallyHiddenWindow() throws Exception {
        onFx(() -> {
            var context = request();
            var result = AppFormDialog.showModal(context).toCompletableFuture();
            var form = (Probe) context.form();
            form.parentWindow().hide();
            assertSame(context, result.getNow(null));
            assertTrue(form.closedCount == 1);
            assertTrue(form.isDisposed());
            assertEquals(ModalResult.None, context.modalResult());
            return null;
        });
    }

    /** A closing hook that hides the stage cannot trigger a second cleanup. */
    @Test
    void hidesDuringAcceptedClose() throws Exception {
        onFx(() -> {
            var context = request();
            var result = AppFormDialog.showModal(context).toCompletableFuture();
            var form = (Probe) context.form();
            context.setOptions((Runnable) form.parentWindow()::hide);
            assertTrue(form.closeForm());
            assertSame(context, result.getNow(null));
            assertEquals(1, form.closedCount);
            return null;
        });
    }

    /** Test form with a controlled start and a vetoable close. */
    public static class Probe extends AppForm {
        private boolean allow = true;
        private int checks;
        private int closedCount;

        //  ● Construction
        /** Creates the registered form. */
        public Probe() {
        }

        //  ● Lifecycle
        /** Supports closure during initialization. */
        @Override
        protected void formInitialize() {
            if (context().options() instanceof ModalResult result) {
                setModalResult(result);
            }
        }
        /** Uses the caller's startup gate when supplied. */
        @Override
        protected CompletionStage<Void> start() {
            return context().options() instanceof CompletionStage<?> gate
                    ? gate.thenApply(ignored -> null) : super.start();
        }
        /** Counts each validation attempt. */
        @Override
        public boolean canCloseForm() {
            checks++;
            return allow;
        }
        /** Supplies the accepted result payload. */
        @Override
        protected void passResultBack() {
            if (modalResult() == ModalResult.Ok) {
                context().setResultData("Saved");
            }
        }
        /** Runs an optional callback during an accepted close. */
        @Override
        protected void closing() {
            if (context().options() instanceof Runnable callback) {
                callback.run();
            }
        }
        /** Records the end of cleanup. */
        @Override
        protected void closed() {
            closedCount++;
        }
    }
}
