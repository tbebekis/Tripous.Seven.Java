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
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;

import javafx.application.Platform;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.layout.StackPane;
import javafx.stage.Modality;
import javafx.stage.Stage;
import javafx.stage.Window;
import org.junit.jupiter.api.Test;
import tripous.desktop.fx.DialogInfo;
import tripous.desktop.fx.DialogWindow;
import tripous.desktop.fx.ModalResult;

import static org.junit.jupiter.api.Assertions.*;

/** Verifies standalone JavaFX dialogs and the separation between caller and input. */
public class DialogWindowTest extends FxTest {
    //  ● Private methods
    /** Finds the window opened by the static convenience methods. */
    private static Probe current() {
        return Window.getWindows().stream().filter(Probe.class::isInstance)
                .map(Probe.class::cast).findFirst().orElseThrow();
    }

    //  ● Requests
    /** A default request has no explicit caller and supplies itself as input. */
    @Test
    void opensWithDefaultInput() throws Exception {
        onFx(() -> {
            var result = DialogWindow.showModal(Probe.class).toCompletableFuture();
            var dialog = current();
            assertNull(dialog.info().caller());
            assertSame(dialog.info(), dialog.inputData());
            assertNull(dialog.resultData());
            assertEquals(ModalResult.None, dialog.modalResult());
            dialog.close();
            assertSame(dialog.info(), result.getNow(null));
            return null;
        });
    }
    /** The caller-only overload must preserve the secondary window as owner and default the input. */
    @Test
    void separatesCallerFromInput() throws Exception {
        onFx(() -> {
            var primary = new Stage();
            var secondary = new Stage();
            var btn = new Button("Open");
            primary.setScene(new Scene(new Button(), 300, 180));
            secondary.setScene(new Scene(btn, 300, 180));
            primary.show();
            secondary.show();
            primary.requestFocus();
            try {
                var stage = DialogWindow.showModal(Probe.class, btn).toCompletableFuture();
                var dialog = current();
                var info = dialog.info();
                assertSame(btn, info.caller());
                assertSame(secondary, info.parent());
                assertSame(secondary, dialog.getOwner());
                assertEquals(Modality.WINDOW_MODAL, dialog.getModality());
                assertSame(info, dialog.inputData());
                assertSame(dialog, info.dialog());
                dialog.setModalResult(ModalResult.None);
                assertTrue(dialog.isShowing());
                assertFalse(stage.isDone());
                dialog.setModalResult(ModalResult.Cancel);
                assertSame(info, stage.getNow(null));
                assertFalse(info.result());
                assertEquals(ModalResult.Cancel, info.modalResult());
                assertEquals(0, dialog.writes);
            } finally {
                secondary.close();
                primary.close();
            }
            return null;
        });
    }
    /** Explicit input can itself be a JavaFX node when both arguments are provided. */
    @Test
    void handlesExplicitInputWithAndWithoutCaller() throws Exception {
        onFx(() -> {
            var first = DialogWindow.showModal(Probe.class, "Input").toCompletableFuture();
            var dialog = current();
            assertEquals("Input", dialog.inputData());
            assertNull(dialog.info().caller());
            assertEquals(Modality.APPLICATION_MODAL, dialog.getModality());
            dialog.close();
            assertEquals(ModalResult.None, first.getNow(null).modalResult());
            var owner = new Stage();
            owner.setScene(new Scene(new Button(), 300, 180));
            owner.show();
            try {
                var input = new Button();
                var second = DialogWindow.showModal(Probe.class, input, owner).toCompletableFuture();
                var other = current();
                assertSame(input, other.inputData());
                assertSame(owner, other.info().caller());
                assertSame(owner, other.getOwner());
                other.setResultData("Output");
                other.setModalResult(ModalResult.Ok);
                assertEquals("Output", second.getNow(null).resultData());
                assertTrue(second.getNow(null).result());
                other.setModalResult(ModalResult.Cancel);
                assertTrue(other.info().result());
            } finally {
                owner.close();
            }
            return null;
        });
    }

    //  ● Initialization and completion
    /** A background completion resumes on JavaFX and only explicit acceptance writes the input. */
    @Test
    void sequencesHooksAndPreservesRequestData() throws Exception {
        var info = new DialogInfo().setTag("Test");
        info.params().put("Name", "Customer");
        var gate = new CompletableFuture<Void>();
        var result = onFx(() -> info.showModal(Probe.class, gate).toCompletableFuture());
        var dialog = (Probe) info.dialog();
        try {
            awaitFx(() -> !dialog.calls.isEmpty(), "Window initialization did not start");
            onFx(() -> {
                assertEquals(List.of("initialize"), dialog.calls);
                assertEquals("Test", dialog.info().tag());
                assertEquals("Customer", dialog.info().params().get("Name"));
                assertSame(gate, dialog.inputData());
                var border = assertInstanceOf(StackPane.class, dialog.getScene().getRoot());
                assertTrue(border.getStyleClass().contains("modal-dialog-border"));
                assertSame(dialog.btn, border.getChildren().getFirst());
                assertThrows(IllegalStateException.class, () -> info.showModal(Probe.class));
                return null;
            });
            gate.complete(null);
            awaitFx(() -> dialog.calls.size() == 2, "Input was not loaded");
            onFx(() -> {
                assertEquals(List.of("initialize", "load"), dialog.calls);
                assertTrue(dialog.onFxThread);
                assertEquals(0, dialog.writes);
                assertFalse(result.isDone());
                dialog.accept();
                assertFalse(dialog.isShowing());
                assertSame(info, result.getNow(null));
                assertTrue(info.result());
                assertEquals("Saved", info.resultData());
                assertEquals(1, dialog.writes);
                return null;
            });
        } finally {
            onFx(() -> {
                dialog.hide();
                return null;
            });
        }
    }
    /** Late completions cannot load controls after a cancellation. */
    @Test
    void skipsLateInitialization() throws Exception {
        var gate = new CompletableFuture<Void>();
        var info = new DialogInfo();
        var result = onFx(() -> info.showModal(Probe.class, gate).toCompletableFuture());
        var dialog = (Probe) info.dialog();
        awaitFx(() -> !dialog.calls.isEmpty(), "Window initialization did not start");
        onFx(() -> {
            dialog.setModalResult(ModalResult.Cancel);
            return null;
        });
        gate.complete(null);
        onFx(() -> {
            assertEquals(List.of("initialize"), dialog.calls);
            assertEquals(ModalResult.Cancel, result.getNow(null).modalResult());
            return null;
        });
    }
    /** Failures in either hook close the window and preserve the original cause. */
    @Test
    void reportsInitializationFailures() throws Exception {
        for (Object input : List.of("fail", CompletableFuture.failedFuture(new IllegalStateException("async")))) {
            var info = new DialogInfo();
            var result = onFx(() -> info.showModal(Probe.class, input).toCompletableFuture());
            var failure = assertThrows(ExecutionException.class, () -> result.get(5, TimeUnit.SECONDS));
            assertInstanceOf(IllegalStateException.class, failure.getCause());
            assertFalse(onFx(() -> info.dialog().isShowing()));
            assertFalse(info.result());
        }
    }

    /** Supplies a real scene and controlled asynchronous hooks. */
    public static class Probe extends DialogWindow {
        private final Button btn = new Button("Save");
        private final List<String> calls = new ArrayList<>();
        private boolean onFxThread;
        private int writes;

        //  ● Construction
        /** Creates the content before modal ownership is assigned. */
        public Probe() {
            setScene(new Scene(btn, 280, 160));
        }

        //  ● Hooks
        /** Defers initialization when given a gate. */
        @Override
        protected CompletionStage<Void> windowInitialize() {
            calls.add("initialize");
            onFxThread = Platform.isFxApplicationThread();
            return inputData() instanceof CompletionStage<?> gate
                    ? gate.thenApply(ignored -> null) : super.windowInitialize();
        }
        /** Records control loading and optionally throws a synchronous error. */
        @Override
        protected CompletionStage<Void> itemToControls() {
            calls.add("load");
            onFxThread &= Platform.isFxApplicationThread();
            if ("fail".equals(inputData())) {
                throw new IllegalStateException("load");
            }
            return super.itemToControls();
        }
        /** Publishes output only when explicitly requested. */
        @Override
        protected CompletionStage<Void> controlsToItem() {
            writes++;
            setResultData("Saved");
            return super.controlsToItem();
        }
        /** Simulates an acceptance handler with a synchronous data transfer. */
        void accept() {
            controlsToItem().thenRun(() -> setModalResult(ModalResult.Ok));
        }
    }
}
