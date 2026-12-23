/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.desktop.fx;

import java.time.LocalDate;
import java.time.DateTimeException;
import java.util.Locale;
import java.util.Objects;

import javafx.beans.value.ChangeListener;
import javafx.event.EventHandler;
import javafx.scene.control.DatePicker;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.util.StringConverter;
import tripous.data.DataColumn;
import tripous.data.DataView;

/** Binds a date picker to a LocalDate column. */
final class DatePickerBinding extends FieldBinding<LocalDate> {
    private final DatePicker picker;
    private final StringConverter<LocalDate> originalConverter;
    private final ChangeListener<LocalDate> valueListener = (observable, previous, value) -> writeValue(value);
    private final EventHandler<KeyEvent> editorHandler = this::editorKeyPressed;
    private boolean posting;

    //  ● Editor handling
    /** Discards pending date text on Escape when the calendar is closed. */
    private void editorKeyPressed(KeyEvent event) {
        if (event.getCode() == KeyCode.ESCAPE && !picker.isShowing() && picker.isEditable()) {
            String displayedText = Objects.requireNonNullElse(picker.getConverter().toString(picker.getValue()), "");
            if (!Objects.equals(displayedText, picker.getEditor().getText())) {
                picker.cancelEdit();
                event.consume();
            }
        }
    }

    //  ● Date conversion
    /** Parses partial Tripous dates while retaining the control's display formatter. */
    private StringConverter<LocalDate> normalizingConverter(StringConverter<LocalDate> display) {
        return new StringConverter<>() {
            /** Formats the date with the original control converter. */
            @Override
            public String toString(LocalDate date) {
                return display.toString(date);
            }
            /** Completes partial text using the current locale and date. */
            @Override
            public LocalDate fromString(String text) {
                try {
                    return DateInput.parse(text, Locale.getDefault(Locale.Category.FORMAT));
                } catch (DateTimeException exception) {
                    // DatePicker cancels invalid edits on focus loss before the Save action runs.
                    if (isManaged() && !posting && !picker.isFocused()) {
                        return picker.getValue();
                    }
                    throw exception;
                }
            }
        };
    }

    //  ● Construction
    /** Initializes the date picker and listens for selected and typed values. */
    DatePickerBinding(DatePicker picker, DataView ds, DataColumn<LocalDate> col) {
        super(picker, ds, col);
        this.picker = picker;
        originalConverter = picker.converterProperty().get();
        picker.setConverter(normalizingConverter(picker.getConverter()));
        initialize();
        picker.valueProperty().addListener(valueListener);
        picker.getEditor().addEventFilter(KeyEvent.KEY_PRESSED, editorHandler);
    }

    //  ● Pending edits
    /** Applies typed date text before a form accepts its result. */
    @Override
    public void applyPendingEdit() {
        if (!postBeforeNavigation() && !isManaged()) {
            picker.cancelEdit();
        }
    }
    /** Validates typed text independently of the automatic focus-loss commit. */
    @Override
    boolean postBeforeNavigation() {
        if (picker.isEditable() && !picker.isDisabled()) {
            if (isManaged() && Objects.equals(picker.getEditor().getText(),
                    picker.getConverter().toString(picker.getValue()))) {
                return true;
            }
            try {
                posting = true;
                picker.commitValue();
            } catch (DateTimeException | IllegalArgumentException exception) {
                return false;
            } finally {
                posting = false;
            }
        }
        return true;
    }

    //  ● Display
    /** Shows the date from the current row. */
    @Override
    void showValue(LocalDate value) {
        picker.setValue(value);
        picker.cancelEdit();
    }

    //  ● Lifecycle
    /** Removes the date picker listener and restores its converter. */
    @Override
    void detachControl() {
        picker.valueProperty().removeListener(valueListener);
        picker.getEditor().removeEventFilter(KeyEvent.KEY_PRESSED, editorHandler);
        picker.setConverter(originalConverter);
    }
}
