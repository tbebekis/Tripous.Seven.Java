/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.tests.fx;

import java.time.LocalDate;
import java.time.LocalDateTime;

import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.DatePicker;
import javafx.scene.control.TextField;
import javafx.scene.layout.VBox;
import javafx.stage.Stage;
import org.junit.jupiter.api.Test;
import tripous.data.DataColumn;
import tripous.data.DataFieldType;
import tripous.data.DateTimeDisplayMode;
import tripous.data.FieldDef;
import tripous.data.FieldFlags;
import tripous.data.MemTable;
import tripous.desktop.fx.ItemBinder;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Exercises all four date-time modes and their shared item lifecycle. */
class DateTimeBindingTest extends FxTest {
    private static final LocalDateTime initial = LocalDateTime.of(2028, 2, 29, 13, 45, 37, 123456700);
    private final DataColumn<LocalDateTime> colWhen = new DataColumn<>("When", LocalDateTime.class);

    //  ● Private methods
    /** Creates an item and an empty second row for navigation checks. */
    private MemTable appointments() {
        var tbl = new MemTable("Appointments");
        tbl.addColumn(colWhen);
        tbl.loadRow(initial);
        tbl.loadRow((Object) null);
        return tbl;
    }
    /** Declares the presentation of a date-time column. */
    private static FieldDef field(DateTimeDisplayMode mode) {
        return new FieldDef().setDataType(DataFieldType.DateTime).setDateTimeDisplayMode(mode);
    }

    //  ● Single editors
    /** Rejects impossible dates and preserves hidden precision until the text changes. */
    @Test
    void editsDefaultFormat() throws Exception {
        onFx(() -> {
            var tbl = appointments();
            var edt = new TextField();
            try (var binder = new ItemBinder(tbl.dataView())) {
                binder.bindDateTime(edt, colWhen);
                assertEquals("2028-02-29 13:45", edt.getText());
                assertTrue(binder.applyPendingEdits());
                assertEquals(initial, tbl.currentRow().get(colWhen));
                edt.setText("2027-02-29 13:45");
                assertFalse(binder.applyPendingEdits());
                assertEquals(initial, tbl.currentRow().get(colWhen));
                edt.setText("2027-02-28 15:06");
                assertTrue(binder.applyPendingEdits());
                assertEquals(LocalDateTime.of(2027, 2, 28, 15, 6), tbl.currentRow().get(colWhen));
                binder.clear();
                var field = field(DateTimeDisplayMode.Default).setEditFormat("dd/MM/yyyy HH:mm:ss");
                binder.bindDateTime(edt, colWhen, field);
                assertEquals("28/02/2027 15:06:00", edt.getText());
                edt.setText("31/12/2030 23:59:59");
                assertTrue(binder.applyPendingEdits());
                assertEquals(LocalDateTime.of(2030, 12, 31, 23, 59, 59), tbl.currentRow().get(colWhen));
                edt.clear();
                assertTrue(binder.applyPendingEdits());
                assertNull(tbl.currentRow().get(colWhen));
            }
            return null;
        });
    }
    /** A date column supports DateOnly and rejects modes that would discard a time. */
    @Test
    void supportsDateColumns() throws Exception {
        onFx(() -> {
            var tbl = new MemTable("Appointments");
            var colDate = new DataColumn<>("Due", LocalDate.class);
            tbl.addColumn(colDate);
            tbl.loadRow(initial.toLocalDate());
            var picker = new DatePicker();
            try (var binder = new ItemBinder(tbl.dataView())) {
                assertThrows(IllegalArgumentException.class,
                        () -> binder.bind(picker, colDate, field(DateTimeDisplayMode.TimeOnly)));
                var field = field(DateTimeDisplayMode.DateOnly).setDataType(DataFieldType.Date);
                binder.bind(picker, colDate, field);
                assertEquals("2028-02-29", picker.getEditor().getText());
                picker.setValue(LocalDate.of(2028, 3, 1));
                assertEquals(LocalDate.of(2028, 3, 1), tbl.currentRow().get(colDate));
            }
            return null;
        });
    }
    /** Stores a changed date at midnight and supports partial date input. */
    @Test
    void editsDateOnly() throws Exception {
        onFx(() -> {
            var tbl = appointments();
            var picker = new DatePicker();
            var original = picker.converterProperty().get();
            try (var binder = new ItemBinder(tbl.dataView())) {
                binder.bindDateTime(picker, colWhen, field(DateTimeDisplayMode.DateOnly));
                assertEquals(initial.toLocalDate(), picker.getValue());
                assertTrue(binder.applyPendingEdits());
                assertEquals(initial, tbl.currentRow().get(colWhen));
                picker.setValue(LocalDate.of(2028, 3, 2));
                assertEquals(LocalDateTime.of(2028, 3, 2, 0, 0), tbl.currentRow().get(colWhen));
                picker.getEditor().setText("2030-03");
                assertTrue(binder.applyPendingEdits());
                assertEquals(LocalDateTime.of(2030, 3, 1, 0, 0), tbl.currentRow().get(colWhen));
                picker.getEditor().clear();
                assertTrue(binder.applyPendingEdits());
                assertNull(tbl.currentRow().get(colWhen));
            }
            assertSame(original, picker.converterProperty().get());
            return null;
        });
    }
    /** Uses strict clock syntax and the reference date only when posting a changed time. */
    @Test
    void editsTimeOnly() throws Exception {
        onFx(() -> {
            var tbl = appointments();
            var edtTime = new TextField();
            try (var binder = new ItemBinder(tbl.dataView())) {
                binder.bindDateTime(edtTime, colWhen, field(DateTimeDisplayMode.TimeOnly).setNullable(false));
                assertEquals("13:45", edtTime.getText());
                assertTrue(binder.applyPendingEdits());
                assertEquals(initial, tbl.currentRow().get(colWhen));
                for (String text : new String[] {"", "24:00", "12:60", "12:30:60", "9:05", "10:00:00.2"}) {
                    edtTime.setText(text);
                    assertFalse(binder.applyPendingEdits(), text);
                    assertEquals(initial, tbl.currentRow().get(colWhen));
                }
                edtTime.setText("09:10:11");
                assertTrue(binder.applyPendingEdits());
                assertEquals(LocalDateTime.of(2000, 1, 1, 9, 10, 11), tbl.currentRow().get(colWhen));
                edtTime.setText("00:00");
                assertTrue(binder.applyPendingEdits());
                assertEquals(LocalDateTime.of(2000, 1, 1, 0, 0), tbl.currentRow().get(colWhen));
            }
            return null;
        });
    }

    //  ● Separate editors
    /** Validates both parts together, preserving seconds and rejecting partially entered new values. */
    @Test
    void combinesBothPartsOnOneRow() throws Exception {
        onFx(() -> {
            var tbl = appointments();
            var picker = new DatePicker();
            var edtTime = new TextField();
            try (var binder = new ItemBinder(tbl.dataView())) {
                binder.bindDateTime(picker, edtTime, colWhen, field(DateTimeDisplayMode.SeparateDateAndTime));
                assertEquals(1, binder.bindings().size());
                var row = binder.currentRow();
                assertEquals("13:45", edtTime.getText());
                picker.setValue(LocalDate.of(2028, 3, 1));
                assertEquals(initial.plusDays(1), row.get(colWhen));
                edtTime.setText("25:10");
                picker.getEditor().setText("2031-02-03");
                binder.dataSource().next();
                assertSame(row, binder.currentRow());
                assertEquals(initial.plusDays(1), row.get(colWhen));
                assertEquals("25:10", edtTime.getText());
                edtTime.setText("17:22:05");
                binder.dataSource().next();
                assertEquals(LocalDateTime.of(2031, 2, 3, 17, 22, 5), row.get(colWhen));
                assertNull(picker.getValue());
                assertEquals("", edtTime.getText());
                picker.setValue(LocalDate.of(2031, 2, 4));
                assertFalse(binder.applyPendingEdits());
                assertNull(binder.currentRow().get(colWhen));
                edtTime.setText("12:30");
                assertTrue(binder.applyPendingEdits());
                assertEquals(LocalDateTime.of(2031, 2, 4, 12, 30), binder.currentRow().get(colWhen));
                edtTime.clear();
                assertTrue(binder.applyPendingEdits());
                assertNull(binder.currentRow().get(colWhen));
                assertNull(picker.getValue());
            }
            return null;
        });
    }
    /** Checks control combinations, read-only state, empty views and listener cleanup. */
    @Test
    void managesBothControls() throws Exception {
        onFx(() -> {
            var tbl = new MemTable("Appointments");
            tbl.addColumn(colWhen);
            var picker = new DatePicker();
            var edtTime = new TextField();
            var field = field(DateTimeDisplayMode.SeparateDateAndTime);
            try (var binder = new ItemBinder(tbl.dataView())) {
                assertThrows(IllegalArgumentException.class, () -> binder.bindDateTime(edtTime, colWhen, field));
                assertThrows(IllegalArgumentException.class, () -> binder.bindDateTime(picker, colWhen, field));
                assertTrue(binder.bindings().isEmpty());
                binder.bindDateTime(picker, edtTime, colWhen, field);
                assertTrue(picker.isDisabled());
                assertTrue(edtTime.isDisabled());
                tbl.loadRow(initial);
                assertFalse(picker.isDisabled());
                assertFalse(edtTime.isDisabled());
                binder.clear();
                binder.bindDateTime(picker, edtTime, colWhen, field.setFlags(FieldFlags.ReadOnlyUI));
                assertTrue(picker.isDisabled());
                assertTrue(edtTime.isDisabled());
                edtTime.setText("01:00");
                picker.setValue(LocalDate.of(2029, 1, 1));
                assertTrue(binder.applyPendingEdits());
                assertEquals(initial, tbl.currentRow().get(colWhen));
            }
            assertFalse(picker.isDisabled());
            assertFalse(edtTime.isDisabled());
            picker.setDisable(true);
            assertFalse(edtTime.isDisabled());
            picker.setValue(null);
            assertEquals(initial, tbl.currentRow().get(colWhen));
            return null;
        });
    }
    /** Keeps invalid input through focus loss and prevents Save until both parts are valid. */
    @Test
    void protectsPendingInputOnFocusLoss() throws Exception {
        var stage = onFx(Stage::new);
        var picker = onFx(DatePicker::new);
        var edtTime = onFx(TextField::new);
        var btnSave = onFx(() -> new Button("Save"));
        var binder = onFx(() -> {
            var item = new ItemBinder(appointments().dataView());
            var field = field(DateTimeDisplayMode.SeparateDateAndTime).setNullable(false);
            item.bindDateTime(picker, edtTime, colWhen, field);
            return item;
        });
        try {
            onFx(() -> {
                stage.setScene(new Scene(new VBox(picker, edtTime, btnSave)));
                stage.show();
                stage.requestFocus();
                picker.requestFocus();
                return null;
            });
            awaitFx(picker::isFocused, "Date did not receive focus");
            onFx(() -> {
                picker.getEditor().setText("invalid");
                edtTime.requestFocus();
                edtTime.setText("18:19");
                btnSave.requestFocus();
                assertTrue(btnSave.isFocused());
                assertFalse(binder.applyPendingEdits());
                assertEquals("invalid", picker.getEditor().getText());
                assertEquals(initial, binder.currentRow().get(colWhen));
                binder.refresh();
                edtTime.requestFocus();
                edtTime.clear();
                btnSave.requestFocus();
                assertFalse(binder.applyPendingEdits());
                assertEquals(initial, binder.currentRow().get(colWhen));
                edtTime.requestFocus();
                edtTime.setText("17:01:02");
                btnSave.requestFocus();
                assertEquals(LocalDateTime.of(2028, 2, 29, 17, 1, 2), binder.currentRow().get(colWhen));
                return null;
            });
        } finally {
            onFx(() -> {
                binder.close();
                stage.close();
                return null;
            });
        }
    }
}
