/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.desktop.fx;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.CompletionStage;
import java.util.function.Function;

import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.SplitPane;
import javafx.scene.control.TextArea;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import javafx.stage.Modality;
import javafx.stage.Stage;
import javafx.stage.Window;
import tripous.Texts;

/** Edits a multiline translation next to the original and keeps failed drafts available for retry. */
final class TranslationEditor extends Stage {
    private final TextArea edtTranslation = new TextArea();
    private final Button btnSave = new Button(Texts.L("Save"));
    private final Button btnCancel = new Button(Texts.L("Cancel"));
    private final CompletableFuture<Void> completion = new CompletableFuture<>();
    private boolean saving;

    //  ● Private methods
    /** Places a caption above a resizable text editor. */
    private static VBox pane(String caption, TextArea edt) {
        var lbl = new Label(caption);
        lbl.setLabelFor(edt);
        edt.setAccessibleText(caption);
        edt.setWrapText(true);
        VBox.setVgrow(edt, Priority.ALWAYS);
        var pane = new VBox(6, lbl, edt);
        pane.setMinWidth(150);
        return pane;
    }
    /** Prevents cancellation and additional writes until the current save completes. */
    private void setSaving(boolean value) {
        saving = value;
        edtTranslation.setEditable(!value);
        btnSave.setDisable(value);
        btnCancel.setDisable(value);
    }
    /** Closes only after persistence succeeds. */
    private void save(Function<String, CompletionStage<Void>> action) {
        if (saving || !isShowing()) {
            return;
        }
        setSaving(true);
        DesktopExceptionHandler.observe(CompletableFuture.completedStage(edtTranslation.getText())
                .thenCompose(action).handleAsync((ignored, failure) -> {
                    if (!isShowing()) {
                        return null;
                    }
                    setSaving(false);
                    if (failure == null) {
                        close();
                    } else {
                        var cause = failure instanceof CompletionException ? failure.getCause() : failure;
                        edtTranslation.requestFocus();
                        DesktopExceptionHandler.observe(MessageBox.error(cause.getMessage(), this));
                    }
                    return null;
                }, Platform::runLater));
    }

    //  ● Construction
    /** Creates a split editor for one resource and language. */
    TranslationEditor(Window owner, String key, String original, String caption, String draft,
                      Function<String, CompletionStage<Void>> action) {
        initOwner(owner);
        initModality(owner == null ? Modality.APPLICATION_MODAL : Modality.WINDOW_MODAL);
        setTitle(Texts.L("Edit Translation"));
        setMinWidth(420);
        setMinHeight(360);
        var edtOriginal = new TextArea(original);
        edtOriginal.setEditable(false);
        edtTranslation.setText(draft);
        var editors = new SplitPane(pane(Texts.L("English"), edtOriginal), pane(caption, edtTranslation));
        VBox.setVgrow(editors, Priority.ALWAYS);
        btnCancel.setCancelButton(true);
        btnCancel.setOnAction(event -> close());
        btnSave.setOnAction(event -> save(action));
        var buttons = new HBox(8, btnSave, btnCancel);
        buttons.setAlignment(Pos.CENTER_RIGHT);
        var lblKey = new Label(key);
        lblKey.setWrapText(true);
        var content = new VBox(10, lblKey, editors, buttons);
        content.setPadding(new Insets(12));
        setScene(new Scene(content, 820, 520));
        setOnCloseRequest(event -> {
            if (saving) {
                event.consume();
            }
        });
        setOnShown(event -> {
            Ui.center(this);
            edtTranslation.requestFocus();
        });
        setOnHidden(event -> completion.complete(null));
    }

    //  ● Modal display
    /** Completes the form operation when the editor closes. */
    CompletionStage<Void> open() {
        show();
        return completion.minimalCompletionStage();
    }
}
