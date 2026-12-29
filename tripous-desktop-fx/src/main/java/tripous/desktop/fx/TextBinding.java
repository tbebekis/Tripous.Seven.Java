/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.desktop.fx;

import java.time.DateTimeException;
import java.util.Objects;
import java.util.function.Function;

import javafx.beans.value.ChangeListener;
import javafx.event.EventHandler;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextInputControl;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import tripous.data.DataColumn;
import tripous.data.DataView;

/** Binds text and applies changes on focus loss. */
final class TextBinding<T> extends FieldBinding<T> {
    private final TextInputControl edt;
    private final Function<String, T> parse;
    private final Function<T, String> format;
    private final Function<T, String> editFormat;
    private T displayedValue;
    private final EventHandler<KeyEvent> keyHandler = this::keyPressed;
    private final ChangeListener<Boolean> focusListener = (observable, previous, focused) -> focusChanged(focused);
    private String displayedText;

    //  ● Private methods
    /** Switches patterns only when the editor contains no unposted input. */
    private void focusChanged(boolean focused) {
        if (DataForm.isConfirmingDiscard(edt))
            return;
        if (!focused) {
            applyPendingEdit();
        }
        if (format != editFormat && edt.isEditable() && Objects.equals(displayedText, edt.getText())) {
            showValue(displayedValue);
        }
    }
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
    TextBinding(TextInputControl edt, DataView ds, DataColumn<T> col,
                Function<String, T> parse, Function<T, String> format) {
        this(edt, ds, col, parse, format, format);
    }
    /** Uses a separate pattern while the editor has focus. */
    TextBinding(TextInputControl edt, DataView ds, DataColumn<T> col, Function<String, T> parse,
                Function<T, String> format, Function<T, String> editFormat) {
        super(edt, ds, col);
        this.editFormat = editFormat;
        this.edt = edt;
        this.parse = parse;
        this.format = format;
        initialize();
        edt.focusedProperty().addListener(focusListener);
        edt.addEventFilter(KeyEvent.KEY_PRESSED, keyHandler);
    }

    //  ● Pending edits
    /** Detects drafts before a discard or reload request. */
    @Override
    boolean hasPendingEdit() {
        return edt.isEditable() && !Objects.equals(displayedText, edt.getText());
    }
    /** Writes the editor contents to the bound row when editable. */
    @Override
    public void applyPendingEdit() {
        if (!postBeforeNavigation() && !isManaged()) {
            edt.setText(displayedText);
        }
    }
    /** Posts valid text and keeps invalid input available for correction. */
    @Override
    boolean postBeforeNavigation() {
        if (!edt.isEditable() || edt.isDisabled() || Objects.equals(displayedText, edt.getText())) {
            return true;
        }
        try {
            T value = parse.apply(edt.getText());
            if (!isNullable() && (value == null || value instanceof String text && text.isBlank())) {
                return false;
            }
            writeValue(value);
        } catch (IllegalArgumentException | ArithmeticException | DateTimeException exception) {
            return false;
        }
        edt.setText(displayedText);
        return true;
    }

    //  ● Event handling
    /** Displays the formatted value, using empty text for null. */
    @Override
    void showValue(T value) {
        displayedValue = value;
        var formatter = edt.isEditable() && edt.isFocused() ? editFormat : format;
        displayedText = Objects.requireNonNullElse(formatter.apply(value), "");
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
