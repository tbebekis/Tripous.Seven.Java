/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.tests.fx;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Locale;

import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ComboBox;
import javafx.scene.control.DatePicker;
import javafx.scene.control.ListView;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.scene.layout.VBox;
import javafx.stage.Stage;
import org.junit.jupiter.api.Test;
import tripous.data.DataColumn;
import tripous.data.DataRow;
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

/** Verifies the optional item field metadata on live JavaFX controls. */
class FieldDefBindingTest extends FxTest {
    //  ● Access and nullability
    /** Combines field and column restrictions and restores the control state on close. */
    @Test
    void respectsReadOnlySources() throws Exception {
        onFx(() -> {
            var tbl = new MemTable("Items");
            var colName = new DataColumn<>("Name", String.class);
            var colFlag = new DataColumn<>("Flag", Boolean.class);
            var colDate = new DataColumn<>("Due", LocalDate.class);
            tbl.addColumn(colName);
            tbl.addColumn(colFlag);
            tbl.addColumn(colDate);
            tbl.loadRow("One", false, null);
            tbl.loadRow("Two", true, null);
            colName.setReadOnly(true);
            var edt = new TextField();
            var edtNotes = new TextArea();
            edtNotes.setEditable(false);
            var ch = new CheckBox();
            var picker = new DatePicker();
            try (var binder = new ItemBinder(tbl.dataView())) {
                binder.bind(edt, colName, new FieldDef());
                binder.bind(edtNotes, colName, new FieldDef());
                binder.bind(ch, colFlag, new FieldDef().setFlags(FieldFlags.ReadOnlyUI));
                binder.bind(picker, colDate, new FieldDef().setFlags(FieldFlags.ReadOnly));
                assertFalse(edt.isEditable());
                assertFalse(edt.isDisabled());
                assertTrue(ch.isDisabled());
                assertTrue(picker.isDisabled());
                edt.setText("Invalid");
                ch.setSelected(true);
                picker.setValue(LocalDate.of(2026, 1, 1));
                assertTrue(binder.applyPendingEdits());
                assertEquals("One", binder.currentRow().get(colName));
                assertFalse(binder.currentRow().get(colFlag));
                assertNull(binder.currentRow().get(colDate));
                binder.dataSource().next();
                assertEquals("Two", edt.getText());
                assertTrue(ch.isDisabled());
                assertTrue(picker.isDisabled());
            }
            assertTrue(edt.isEditable());
            assertFalse(edtNotes.isEditable());
            assertFalse(ch.isDisabled());
            assertFalse(picker.isDisabled());
            return null;
        });
    }
    /** Required rejects empty text and choices even when both descriptors permit storage of null. */
    @Test
    void enforcesRequiredIndependentlyOfNullability() throws Exception {
        onFx(() -> {
            var tbl = new MemTable("Tasks");
            var colName = new DataColumn<>("Name", String.class);
            var colStatus = new DataColumn<>("Status", String.class);
            tbl.addColumn(colName);
            tbl.addColumn(colStatus);
            tbl.loadRow(null, "New");
            var field = new FieldDef().setFlags(FieldFlags.Required);
            assertTrue(field.isNullable());
            var edt = new TextField();
            var cbo = new ComboBox<String>();
            try (var binder = new ItemBinder(tbl.dataView())) {
                binder.bind(edt, colName, field);
                binder.bind(cbo, colStatus, List.of("New", "   "), field);
                assertFalse(binder.applyPendingEdits());
                edt.setText("Task");
                assertTrue(binder.applyPendingEdits());
                edt.setText("   ");
                assertFalse(binder.applyPendingEdits());
                assertEquals("Task", binder.currentRow().get(colName));
                cbo.getSelectionModel().select(1);
                assertEquals("New", binder.currentRow().get(colStatus));
                assertEquals("New", cbo.getValue());
                assertTrue(field.isNullable());
            }
            return null;
        });
    }
    /** Rejects empty required edits and converts blank nullable text to null. */
    @Test
    void validatesRequiredValues() throws Exception {
        onFx(() -> {
            var tbl = new MemTable("Items");
            var colName = new DataColumn<>("Name", String.class);
            var colNotes = new DataColumn<>("Notes", String.class);
            var colQty = new DataColumn<>("Qty", Integer.class);
            var colDate = new DataColumn<>("Due", LocalDate.class);
            colQty.setAllowDbNull(false);
            tbl.addColumn(colName);
            tbl.addColumn(colNotes);
            tbl.addColumn(colQty);
            tbl.addColumn(colDate);
            var date = LocalDate.of(2026, 12, 31);
            tbl.loadRow(null, "Old", 3, date);
            tbl.loadRow("Two", null, 2, null);
            var edtName = new TextField();
            var edtNotes = new TextArea();
            var edtQty = new TextField();
            var picker = new DatePicker();
            try (var binder = new ItemBinder(tbl.dataView())) {
                binder.bind(edtName, colName, new FieldDef().setNullable(false));
                binder.bind(edtNotes, colNotes, new FieldDef());
                binder.bindNumber(edtQty, colQty, Locale.US, new FieldDef());
                binder.bind(picker, colDate, new FieldDef().setNullable(false));
                var row = binder.currentRow();
                assertFalse(binder.applyPendingEdits());
                edtName.setText("Name");
                edtNotes.setText("  ");
                assertTrue(binder.applyPendingEdits());
                assertNull(row.get(colNotes));
                edtName.setText(" ");
                binder.dataSource().next();
                assertSame(row, binder.currentRow());
                assertFalse(binder.applyPendingEdits());
                assertEquals("Name", row.get(colName));
                binder.refresh();
                edtQty.clear();
                assertFalse(binder.applyPendingEdits());
                assertEquals(3, row.get(colQty));
                edtQty.setText("4");
                picker.getEditor().clear();
                assertFalse(binder.applyPendingEdits());
                assertEquals(date, row.get(colDate));
                picker.getEditor().setText("2030-03");
                assertTrue(binder.applyPendingEdits());
                assertEquals(LocalDate.of(2030, 3, 1), row.get(colDate));
            }
            return null;
        });
    }
    /** Protects required lookup keys and disables read-only lists. */
    @Test
    void appliesLookupConstraints() throws Exception {
        onFx(() -> {
            var tbl = new MemTable("Items");
            var colKey = new DataColumn<>("Country", Integer.class);
            tbl.addColumn(colKey);
            tbl.loadRow(1);
            var tblChoices = new MemTable("Countries");
            var colId = new DataColumn<>("Id", Integer.class);
            var colName = new DataColumn<>("Name", String.class);
            tblChoices.addColumn(colId);
            tblChoices.addColumn(colName);
            tblChoices.loadRow(1, "Greece");
            tblChoices.loadRow(2, "Italy");
            var cbo = new ComboBox<DataRow>();
            var lbo = new ListView<DataRow>();
            try (var binder = new ItemBinder(tbl.dataView())) {
                binder.bind(cbo, colKey, tblChoices.dataView(), colId, colName, new FieldDef().setNullable(false));
                binder.bind(lbo, colKey, tblChoices.dataView(), colId, colName,
                        new FieldDef().setFlags(FieldFlags.ReadOnlyUI));
                assertTrue(lbo.isDisabled());
                cbo.getSelectionModel().clearSelection();
                assertEquals(1, binder.currentRow().get(colKey));
                assertEquals(1, cbo.getValue().get(colId));
                cbo.getSelectionModel().select(1);
                assertEquals(2, binder.currentRow().get(colKey));
                assertEquals(1, lbo.getSelectionModel().getSelectedIndex());
            }
            return null;
        });
    }

    //  ● Boolean fields
    /** Only marked integral columns use zero and one for newly edited values. */
    @Test
    void preservesIntegerBooleanSemantics() throws Exception {
        onFx(() -> {
            var tbl = new MemTable("Items");
            var colFlag = new DataColumn<>("Flag", Integer.class);
            var colLong = new DataColumn<>("LongFlag", Long.class);
            colLong.extendedProperties().put("IsCheckBox", true);
            tbl.addColumn(colFlag);
            tbl.addColumn(colLong);
            tbl.loadRow(-3, Long.MIN_VALUE);
            tbl.loadRow(null, 0L);
            var ch = new CheckBox();
            var chLong = new CheckBox();
            try (var binder = new ItemBinder(tbl.dataView())) {
                assertThrows(IllegalArgumentException.class, () -> binder.bind(ch, colFlag, new FieldDef()));
                assertTrue(binder.bindings().isEmpty());
                binder.bind(ch, colFlag, new FieldDef().setFlags(FieldFlags.Boolean));
                binder.bind(chLong, colLong, null);
                assertTrue(ch.isSelected());
                assertTrue(chLong.isSelected());
                assertTrue(binder.applyPendingEdits());
                assertEquals(-3, binder.currentRow().get(colFlag));
                ch.fire();
                chLong.fire();
                assertEquals(0, binder.currentRow().get(colFlag));
                assertEquals(0L, binder.currentRow().get(colLong));
                binder.dataSource().next();
                assertFalse(ch.isSelected());
                assertFalse(chLong.isSelected());
                ch.fire();
                chLong.fire();
                assertEquals(1, binder.currentRow().get(colFlag));
                assertEquals(1L, binder.currentRow().get(colLong));
            }
            return null;
        });
    }

    //  ● Formats
    /** Rejects fractional and overflowing integers, including localized grouped input. */
    @Test
    void parsesExactIntegralEdits() throws Exception {
        onFx(() -> {
            var tbl = new MemTable("Items");
            var colQty = new DataColumn<>("Qty", Integer.class);
            tbl.addColumn(colQty);
            tbl.loadRow(5);
            var edtQty = new TextField();
            try (var binder = new ItemBinder(tbl.dataView())) {
                binder.bindNumber(edtQty, colQty, Locale.US,
                        new FieldDef().setDisplayFormat("D4").setEditFormat("N0"));
                assertEquals("0005", edtQty.getText());
                for (String invalid : new String[] {"1.5", "2,147,483,648", "2,34", "5a"}) {
                    edtQty.setText(invalid);
                    assertFalse(binder.applyPendingEdits(), invalid);
                    assertEquals(5, binder.currentRow().get(colQty));
                    assertEquals(invalid, edtQty.getText());
                }
                edtQty.setText("1,234");
                assertTrue(binder.applyPendingEdits());
                assertEquals(1234, binder.currentRow().get(colQty));
                edtQty.clear();
                assertTrue(binder.applyPendingEdits());
                assertNull(binder.currentRow().get(colQty));
            }
            return null;
        });
    }
    /** Switches localized display and edit formats without posting rounded display values. */
    @Test
    void switchesFormatsOnFocus() throws Exception {
        var stage = onFx(Stage::new);
        var tbl = new MemTable("Items");
        var colPrice = new DataColumn<>("Price", BigDecimal.class);
        var colDate = new DataColumn<>("Due", LocalDate.class);
        var edtPrice = onFx(TextField::new);
        var picker = onFx(DatePicker::new);
        var btnSave = onFx(() -> new Button("Save"));
        var price = new BigDecimal("1234.56789");
        var binder = onFx(() -> {
            tbl.addColumn(colPrice);
            tbl.addColumn(colDate);
            tbl.loadRow(price, LocalDate.of(2026, 12, 31));
            var item = new ItemBinder(tbl.dataView());
            item.bindNumber(edtPrice, colPrice, Locale.GERMANY,
                    new FieldDef().setDisplayFormat("N2").setEditFormat("0.000"));
            item.bind(picker, colDate, new FieldDef().setDisplayFormat("dd.MM.yyyy").setEditFormat("yyyy/MM/dd"));
            return item;
        });
        try {
            onFx(() -> {
                stage.setScene(new Scene(new VBox(btnSave, edtPrice, picker)));
                stage.show();
                stage.requestFocus();
                btnSave.requestFocus();
                return null;
            });
            awaitFx(btnSave::isFocused, "Save did not receive focus");
            onFx(() -> {
                assertEquals("1.234,57", edtPrice.getText());
                assertEquals("31.12.2026", picker.getEditor().getText());
                edtPrice.requestFocus();
                assertEquals("1234,568", edtPrice.getText());
                picker.requestFocus();
                assertEquals("2026/12/31", picker.getEditor().getText());
                assertEquals(price, binder.currentRow().get(colPrice));
                picker.getEditor().setText("2027/03/15");
                edtPrice.requestFocus();
                assertEquals("15.03.2027", picker.getEditor().getText());
                edtPrice.setText("75,25");
                btnSave.requestFocus();
                assertTrue(binder.applyPendingEdits());
                assertEquals("75,25", edtPrice.getText());
                assertEquals(new BigDecimal("75.25"), binder.currentRow().get(colPrice));
                assertEquals(LocalDate.of(2027, 3, 15), binder.currentRow().get(colDate));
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
