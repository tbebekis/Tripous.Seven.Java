/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.desktop.fx;

import java.time.DateTimeException;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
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

/** Shares date conversion, editing and listener lifetime across picker bindings. */
abstract class PickerBinding<T> extends FieldBinding<T> {
    final DatePicker picker;
    private final StringConverter<LocalDate> originalConverter;
    private final ChangeListener<LocalDate> valueListener = (observable, previous, value) -> dateChanged(value);
    private final EventHandler<KeyEvent> editorHandler = this::editorKeyPressed;
    private final DateTimeFormatter displayFormat;
    private final DateTimeFormatter editFormat;
    private final ChangeListener<Boolean> focusListener = (observable, previous, focused) -> changeFormat(focused);
    private boolean editing;
    private boolean posting;

    //  ● Editor handling
    /** Changes representation without discarding invalid or pending text. */
    private void changeFormat(boolean focused) {
        String text = picker.getEditor().getText();
        boolean clean = Objects.equals(text, picker.getConverter().toString(picker.getValue()));
        editing = focused;
        if (clean) {
            picker.cancelEdit();
        }
    }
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
    /** Tries the configured editor pattern before normalizing partial dates. */
    private LocalDate parseDate(String text) {
        if (text == null || text.isBlank()) {
            if (!isNullable()) {
                throw new DateTimeException("A date is required.");
            }
            return null;
        }
        DateTimeFormatter pattern = editFormat != null ? editFormat : displayFormat;
        if (pattern != null) {
            try {
                return LocalDate.parse(text.strip(), pattern);
            } catch (DateTimeParseException ignored) {
                // Partial dates still follow the Tripous date-entry rules.
            }
        }
        return DateInput.parse(text, Locale.getDefault(Locale.Category.FORMAT));
    }
    /** Parses partial Tripous dates while retaining the control's display formatter. */
    private StringConverter<LocalDate> normalizingConverter(StringConverter<LocalDate> display) {
        return new StringConverter<>() {
            /** Formats the date with the original control converter. */
            @Override
            public String toString(LocalDate date) {
                DateTimeFormatter pattern = editing && editFormat != null ? editFormat : displayFormat;
                return pattern == null || date == null ? display.toString(date) : pattern.format(date);
            }
            /** Completes partial text using the current locale and date. */
            @Override
            public LocalDate fromString(String text) {
                try {
                    if (isManaged() && Objects.equals(text, toString(picker.getValue()))) {
                        return picker.getValue();
                    }
                    return parseDate(text);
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
    PickerBinding(DatePicker picker, DataView ds, DataColumn<T> col, String displayPattern, String editPattern) {
        super(picker, ds, col);
        this.picker = picker;
        displayFormat = FieldFormats.date(displayPattern);
        editFormat = FieldFormats.date(editPattern);
        editing = picker.isFocused();
        originalConverter = picker.converterProperty().get();
    }

    //  ● Initialization
    /** Connects the picker after all parts of the editor are ready. */
    final void connect() {
        picker.setConverter(normalizingConverter(picker.getConverter()));
        initialize();
        picker.valueProperty().addListener(valueListener);
        if (editFormat != null) {
            picker.focusedProperty().addListener(focusListener);
        }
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
    /** Detects drafts before a discard or reload request. */
    @Override
    boolean hasPendingEdit() {
        return picker.isEditable() && !Objects.equals(picker.getEditor().getText(),
                Objects.requireNonNullElse(picker.getConverter().toString(picker.getValue()), ""));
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
    /** Handles a selected or committed date. */
    abstract void dateChanged(LocalDate value);
    /** Shows the date from the current row. */
    final void showDate(LocalDate value) {
        picker.setValue(value);
        picker.cancelEdit();
    }

    //  ● Lifecycle
    /** Removes the date picker listener and restores its converter. */
    @Override
    void detachControl() {
        picker.valueProperty().removeListener(valueListener);
        picker.focusedProperty().removeListener(focusListener);
        picker.getEditor().removeEventFilter(KeyEvent.KEY_PRESSED, editorHandler);
        picker.setConverter(originalConverter);
    }
}
