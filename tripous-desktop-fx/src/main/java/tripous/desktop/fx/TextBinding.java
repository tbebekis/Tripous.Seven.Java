/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.desktop.fx;

import java.util.Objects;
import java.util.function.Function;

import javafx.beans.value.ChangeListener;
import javafx.event.EventHandler;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextInputControl;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import tripous.data.DataColumn;
import tripous.data.DataSource;

/** Binds text and applies changes on focus loss. */
final class TextBinding<T> extends FieldBinding<T> {
    private final TextInputControl edt;
    private final Function<String, T> parse;
    private final Function<T, String> format;
    private final EventHandler<KeyEvent> keyHandler = this::keyPressed;
    private final ChangeListener<Boolean> focusListener = (observable, previous, focused) -> {
        if (!focused) {
            applyPendingEdit();
        }
    };
    private String displayedText;

    //  ● Private methods
    /** Discards an uncommitted edit on Escape or inserts a multiline break. */
    private void keyPressed(KeyEvent event) {
        if (event.getCode() == KeyCode.ESCAPE && !Objects.equals(displayedText, edt.getText())) {
            edt.setText(displayedText);
            event.consume();
        } else if (edt instanceof TextArea && event.getCode() == KeyCode.ENTER && event.isShiftDown()) {
            event.consume();
            if (edt.isEditable() && !edt.isDisabled()) {
                edt.replaceSelection("\n");
            }
        }
    }
    //  ● Construction
    /** Installs focus and keyboard handlers for applying edits. */
    TextBinding(TextInputControl edt, DataSource ds, DataColumn<T> col,
                Function<String, T> parse, Function<T, String> format) {
        super(edt, ds, col);
        this.edt = edt;
        this.parse = parse;
        this.format = format;
        initialize();
        edt.focusedProperty().addListener(focusListener);
        edt.addEventFilter(KeyEvent.KEY_PRESSED, keyHandler);
    }

    //  ● Pending edits
    /** Writes the editor contents to the bound row when editable. */
    @Override
    public void applyPendingEdit() {
        if (edt.isEditable() && !Objects.equals(displayedText, edt.getText())) {
            T value;
            try {
                value = parse.apply(edt.getText());
            } catch (NumberFormatException | ArithmeticException exception) {
                edt.setText(displayedText);
                return;
            }
            writeValue(value);
            edt.setText(displayedText);
        }
    }

    //  ● Event handling
    /** Displays the formatted value, using empty text for null. */
    @Override
    void showValue(T value) {
        displayedText = Objects.requireNonNullElse(format.apply(value), "");
        edt.setText(displayedText);
    }

    //  ● Lifecycle
    /** Removes the handler installed for this editor. */
    @Override
    void detachControl() {
        edt.focusedProperty().removeListener(focusListener);
        edt.removeEventFilter(KeyEvent.KEY_PRESSED, keyHandler);
    }
}
