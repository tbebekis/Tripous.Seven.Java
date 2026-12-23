/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.tests.fx;

import java.time.LocalDate;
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
import tripous.data.MemTable;
import tripous.desktop.fx.ItemBinder;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Exercises grouped field edits and listener lifetime through the public API. */
class ItemBinderTest extends FxTest {
    //  ● Synchronization
    /** Follows an empty view, model edits and navigation without overwriting unposted text. */
    @Test
    void followsViewAndRefreshesOnDemand() throws Exception {
        onFx(() -> {
            var tbl = new MemTable("Items");
            var colName = new DataColumn<>("Name", String.class);
            var colNotes = new DataColumn<>("Notes", String.class);
            var colActive = new DataColumn<>("Active", Boolean.class);
            tbl.addColumn(colName);
            tbl.addColumn(colNotes);
            tbl.addColumn(colActive);
            var DS = tbl.dataView();
            var edtName = new TextField();
            var edtNotes = new TextArea();
            var chActive = new CheckBox();
            try (var binder = new ItemBinder(DS)) {
                assertSame(DS, binder.dataSource());
                assertNull(binder.currentRow());
                binder.bind(edtName, colName);
                binder.bind(edtNotes, colNotes);
                binder.bind(chActive, colActive);
                assertTrue(edtName.isDisabled());
                tbl.loadRow("One", "A", false);
                tbl.loadRow("Two", "B", true);
                DS.first();
                var row = DS.current();
                assertSame(row, binder.currentRow());
                assertFalse(edtName.isDisabled());
                assertEquals("One", edtName.getText());
                edtName.setText("Edited");
                chActive.setSelected(true);
                assertTrue(row.get(colActive));
                assertEquals("Edited", edtName.getText());
                edtNotes.setText("Updated");
                assertTrue(binder.applyPendingEdits());
                assertEquals("Edited", row.get(colName));
                assertEquals("Updated", row.get(colNotes));
                row.set(colName, "External");
                assertEquals("External", edtName.getText());
                edtName.setText("Discard");
                binder.refresh();
                assertEquals("External", edtName.getText());
                edtNotes.setText("Posted");
                DS.next();
                assertEquals("Posted", row.get(colNotes));
                assertSame(DS.current(), binder.currentRow());
                assertEquals("Two", edtName.getText());
                assertEquals("B", edtNotes.getText());
            }
            return null;
        });
    }
    /** Preserves invalid input when the user clicks away before the Save action. */
    @Test
    void rejectsInvalidEditsAfterFocusLoss() throws Exception {
        var stage = onFx(Stage::new);
        var tbl = new MemTable("Lines");
        var colUnits = new DataColumn<>("Units", Integer.class);
        var colDate = new DataColumn<>("Due", LocalDate.class);
        var date = LocalDate.of(2026, 12, 31);
        var edtUnits = onFx(TextField::new);
        var picker = onFx(DatePicker::new);
        var btnSave = onFx(() -> new Button("Save"));
        var binder = onFx(() -> {
            tbl.addColumn(colUnits);
            tbl.addColumn(colDate);
            tbl.loadRow(1, date);
            tbl.loadRow(2, null);
            var item = new ItemBinder(tbl.dataView());
            item.bindNumber(edtUnits, colUnits, Locale.ROOT);
            item.bind(picker, colDate);
            return item;
        });
        try {
            onFx(() -> {
                stage.setScene(new Scene(new VBox(edtUnits, picker, btnSave)));
                stage.show();
                stage.requestFocus();
                edtUnits.requestFocus();
                return null;
            });
            awaitFx(edtUnits::isFocused, "The numeric field did not receive focus");
            onFx(() -> {
                var row = binder.currentRow();
                edtUnits.setText("oops");
                btnSave.requestFocus();
                assertTrue(btnSave.isFocused());
                assertFalse(binder.applyPendingEdits());
                binder.dataSource().next();
                assertSame(row, binder.currentRow());
                assertEquals("oops", edtUnits.getText());
                assertEquals(1, row.get(colUnits));
                edtUnits.setText("7");
                assertTrue(binder.applyPendingEdits());
                assertEquals(7, row.get(colUnits));
                picker.requestFocus();
                return null;
            });
            awaitFx(picker::isFocused, "The date picker did not receive focus");
            onFx(() -> {
                picker.getEditor().setText("bad date");
                assertFalse(binder.applyPendingEdits());
                btnSave.requestFocus();
                assertTrue(btnSave.isFocused());
                assertFalse(binder.applyPendingEdits());
                assertEquals("bad date", picker.getEditor().getText());
                assertEquals(date, binder.currentRow().get(colDate));
                picker.getEditor().setText("2030-03");
                assertTrue(binder.applyPendingEdits());
                assertEquals(LocalDate.of(2030, 3, 1), binder.currentRow().get(colDate));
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

    //  ● Lifecycle
    /** Releases individual fields, lookup listeners and all remaining controls on close. */
    @Test
    void clearsAndReusesBindings() throws Exception {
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
            var dsChoices = tblChoices.dataView();
            var cbo = new ComboBox<DataRow>();
            var lbo = new ListView<DataRow>();
            var binder = new ItemBinder(tbl.dataView());
            var bindings = binder.bindings();
            var first = binder.bind(cbo, colKey, dsChoices, colId, colName);
            binder.bind(lbo, colKey, dsChoices, colId, colName);
            assertSame(first, bindings.getFirst());
            assertThrows(UnsupportedOperationException.class, bindings::clear);
            cbo.getSelectionModel().select(1);
            assertEquals(2, binder.currentRow().get(colKey));
            assertEquals(1, lbo.getSelectionModel().getSelectedIndex());
            first.close();
            assertEquals(1, bindings.size());
            lbo.getSelectionModel().select(0);
            assertEquals(1, binder.currentRow().get(colKey));
            assertEquals(1, cbo.getSelectionModel().getSelectedIndex());
            binder.clear();
            assertTrue(bindings.isEmpty());
            tblChoices.loadRow(3, "Spain");
            assertEquals(2, lbo.getItems().size());
            lbo.getSelectionModel().select(1);
            assertEquals(1, binder.currentRow().get(colKey));
            var edt = new TextField();
            binder.bindNumber(edt, colKey, Locale.ROOT);
            assertEquals("1", edt.getText());
            edt.setText("4");
            binder.close();
            binder.close();
            assertTrue(bindings.isEmpty());
            assertEquals(1, tbl.currentRow().get(colKey));
            tbl.currentRow().set(colKey, 2);
            assertEquals("4", edt.getText());
            assertThrows(IllegalStateException.class, () -> binder.bindNumber(edt, colKey, Locale.ROOT));
            assertEquals("4", edt.getText());
            return null;
        });
    }
}
