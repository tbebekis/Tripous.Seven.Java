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
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.Objects;

import javafx.beans.value.ChangeListener;
import javafx.event.EventHandler;
import javafx.scene.control.DatePicker;
import javafx.scene.control.TextField;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import tripous.Sys;
import tripous.data.DataColumn;
import tripous.data.DataView;

/** Binds a date picker and an optional time editor to one date-time column. */
final class DatePartsBinding extends PickerBinding<LocalDateTime> {
    private final TextField edtTime;
    private final boolean initiallyDisabled;
    private final ChangeListener<Boolean> disabledListener = (source, previous, disabled) -> updateDisabled();
    private final ChangeListener<Boolean> focusListener = (source, previous, focused) -> {
        if (!focused) {
            applyPendingEdit();
        }
    };
    private final EventHandler<KeyEvent> keyHandler = this::keyPressed;
    private LocalDateTime displayed;
    private String displayedTime;
    private boolean readingDate;

    //  ● Private methods
    /** Mirrors row availability and field restrictions without enabling a pre-disabled editor. */
    private void updateDisabled() {
        edtTime.setDisable(initiallyDisabled || picker.isDisable());
    }
    /** Discards unposted edits to the combined field on Escape. */
    private void keyPressed(KeyEvent event) {
        if (event.getCode() == KeyCode.ESCAPE && !Objects.equals(displayedTime, edtTime.getText())) {
            refresh();
            event.consume();
        }
    }
    /** Keeps hidden seconds and fractional precision when the visible time has not changed. */
    private LocalTime readTime() {
        String text = edtTime.isDisabled() || !edtTime.isEditable() ? displayedTime : edtTime.getText();
        if (displayed != null && Objects.equals(text, displayedTime)) {
            return displayed.toLocalTime();
        }
        return text == null || text.isBlank() ? null : FieldFormats.parseTime(text);
    }
    /** Combines both parts before writing and keeps an incomplete new entry available for correction. */
    private boolean postParts(LocalDate date) {
        try {
            LocalDate original = displayed == null ? null : displayed.toLocalDate();
            if (Objects.equals(date, original) && (edtTime == null || Objects.equals(displayedTime, edtTime.getText()))) {
                return true;
            }
            LocalTime time = edtTime == null ? LocalTime.MIDNIGHT : readTime();
            LocalDateTime value = date == null || time == null ? null : date.atTime(time);
            if (value == null && (!isNullable() || displayed == null)) {
                return false;
            }
            writeValue(value);
            return true;
        } catch (DateTimeException | IllegalArgumentException exception) {
            return false;
        }
    }

    //  ● Construction
    /** Uses the configured date pattern and an invariant clock for split fields. */
    DatePartsBinding(DatePicker picker, TextField edtTime, DataView ds, DataColumn<LocalDateTime> col) {
        super(picker, ds, col, Sys.settings().dateFormat(), null);
        this.edtTime = edtTime;
        initiallyDisabled = edtTime != null && edtTime.isDisable();
        connect();
        if (edtTime != null) {
            updateDisabled();
            picker.disableProperty().addListener(disabledListener);
            edtTime.focusedProperty().addListener(focusListener);
            edtTime.addEventFilter(KeyEvent.KEY_PRESSED, keyHandler);
        }
    }

    //  ● Synchronization
    /** Posts calendar selections immediately, leaving typed input to the combined commit. */
    @Override
    void dateChanged(LocalDate value) {
        if (!readingDate && canWrite()) {
            picker.cancelEdit();
            postParts(value);
        }
    }
    /** Detects drafts before a discard or reload request. */
    @Override
    boolean hasPendingEdit() {
        return super.hasPendingEdit() || edtTime != null && edtTime.isEditable()
                && !Objects.equals(displayedTime, edtTime.getText());
    }
    /** Validates typed picker text before combining it with the time. */
    @Override
    boolean postBeforeNavigation() {
        if (!canWrite()) {
            return true;
        }
        readingDate = true;
        try {
            if (!super.postBeforeNavigation()) {
                return false;
            }
        } finally {
            readingDate = false;
        }
        return postParts(picker.getValue());
    }
    /** Refreshes both editors from the same model value. */
    @Override
    void showValue(LocalDateTime value) {
        displayed = value;
        showDate(value == null ? null : value.toLocalDate());
        if (edtTime != null) {
            displayedTime = value == null ? "" : FieldFormats.timeDisplay.format(value);
            edtTime.setText(displayedTime);
        }
    }

    //  ● Lifecycle
    /** Releases both editors and restores the time editor's original availability. */
    @Override
    void detachControl() {
        if (edtTime != null) {
            picker.disableProperty().removeListener(disabledListener);
            edtTime.focusedProperty().removeListener(focusListener);
            edtTime.removeEventFilter(KeyEvent.KEY_PRESSED, keyHandler);
            edtTime.setDisable(initiallyDisabled);
        }
        super.detachControl();
    }
}
