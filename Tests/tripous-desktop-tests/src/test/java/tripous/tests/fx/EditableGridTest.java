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
import java.time.LocalDateTime;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.TableCell;
import javafx.scene.control.TableView;
import javafx.scene.control.TextField;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.VBox;
import javafx.stage.Stage;
import org.junit.jupiter.api.Test;
import tripous.TypeStore;
import tripous.data.DataColumn;
import tripous.data.DataColumnType;
import tripous.data.DataRegistry;
import tripous.data.DataRow;
import tripous.data.DateTimeDisplayMode;
import tripous.data.FieldFlags;
import tripous.data.MemTable;
import tripous.data.SelectDef;
import tripous.data.TableDef;
import tripous.desktop.fx.GridBinder;
import tripous.desktop.fx.GridColumnDef;

import static org.junit.jupiter.api.Assertions.*;

/** Exercises generated editors in a live, virtualized JavaFX grid. */
class EditableGridTest extends FxTest {
    private enum GridPriority {
        Normal, Urgent
    }

    //  ● Private methods
    /** Displays a grid and forces the first visible cells to be created. */
    private static Stage show(TableView<DataRow> grid, Button btnSave) {
        var stage = new Stage();
        stage.setScene(new Scene(new VBox(grid, btnSave), 800, 360));
        stage.show();
        stage.requestFocus();
        grid.applyCss();
        grid.layout();
        return stage;
    }
    /** Starts editing the current row in the selected visible column. */
    private static TextField edit(TableView<DataRow> grid, int index) {
        return editor(grid, index, TextField.class);
    }
    /** Finds the requested control in the actual editing cell. */
    private static <T> T editor(TableView<DataRow> grid, int index, Class<T> type) {
        grid.applyCss();
        grid.layout();
        var column = grid.getVisibleLeafColumn(index);
        int row = grid.getSelectionModel().getSelectedIndex();
        grid.getSelectionModel().clearAndSelect(row, column);
        grid.edit(row, column);
        for (var node : grid.lookupAll(".table-cell")) {
            if (node instanceof TableCell<?, ?> cell && cell.isEditing() && cell.getTableColumn() == column) {
                return assertInstanceOf(type, cell.getGraphic());
            }
        }
        throw new AssertionError("Missing editor for " + column.getId());
    }
    /** Sends one keyboard command through the actual editor or grid event filters. */
    private static void press(javafx.scene.Node node, KeyCode key) {
        node.fireEvent(new KeyEvent(KeyEvent.KEY_PRESSED, "", "", key, false, false, false, false));
    }

    //  ● Metadata
    /** Only eligible columns receive an editor, even with conflicting metadata. */
    @Test
    void combinesRestrictionsAndRestoresGrid() throws Exception {
        onFx(() -> {
            var tbl = new MemTable("Sales");
            var table = new TableDef();
            var colQty = new DataColumn<>("Qty", Integer.class);
            tbl.addColumn(colQty);
            for (String name : List.of("Locked", "Field", "UI", "Layout", "Reference", "Notes")) {
                tbl.addColumn(new DataColumn<>(name, String.class));
            }
            tbl.findColumn("Locked").setReadOnly(true);
            table.addString("Field").setFlags(FieldFlags.ReadOnly);
            table.addString("UI").setFlags(FieldFlags.ReadOnlyUI);
            table.addString("Reference").setLocator("Countries");
            table.addString("Notes").setMemo();
            var colTotal = new DataColumn<>("Total", Integer.class);
            tbl.addColumn(colTotal);
            colTotal.setExpression("Qty * 2");
            tbl.addColumn(new DataColumn<>("When", LocalDateTime.class));
            table.addDateTime("When").setFlags(FieldFlags.ReadOnlyUI);
            var layout = tbl.columns().stream().map(GridColumnDef::from).toList();
            layout.get(1).setReadOnly(false);
            layout.get(4).setReadOnly(true);
            var grid = new TableView<DataRow>();
            try (var binder = GridBinder.bindEditableGrid(grid, tbl.dataView(), null, table, layout, Locale.US, false)) {
                assertTrue(grid.isEditable());
                assertTrue(grid.getColumns().getFirst().isEditable());
                for (var col : grid.getColumns().subList(1, grid.getColumns().size())) {
                    assertFalse(col.isEditable(), col.getId());
                }
                assertFalse(layout.get(1).isReadOnly());
            }
            assertFalse(grid.isEditable());
            assertTrue(grid.getColumns().isEmpty());
            grid.setEditable(true);
            try (var binder = GridBinder.bindGrid(grid, tbl.dataView())) {
                assertFalse(grid.getColumns().getFirst().isEditable());
            }
            assertTrue(grid.isEditable());
            return null;
        });
    }

    //  ● Text and numbers
    /** Keeps rounded edit patterns from truncating existing values and checks exact integer limits. */
    @Test
    void editsLocalizedNumbers() throws Exception {
        onFx(() -> {
            var tbl = new MemTable("Sales");
            var colAmount = new DataColumn<>("Amount", BigDecimal.class);
            var colQty = new DataColumn<>("Qty", Long.class);
            colQty.setAllowDbNull(false);
            tbl.addColumn(colAmount);
            tbl.addColumn(colQty);
            var amount = new BigDecimal("1234.56789");
            tbl.loadRow(amount, 1L);
            var layout = List.of(GridColumnDef.from(colAmount).setDisplayFormat("N2").setEditFormat("0.000"),
                    GridColumnDef.from(colQty));
            var grid = new TableView<DataRow>();
            try (var binder = GridBinder.bindEditableGrid(grid, tbl.dataView(), null, null, layout, Locale.GERMANY, true)) {
                var stage = show(grid, new Button());
                try {
                    var edt = edit(grid, 0);
                    assertEquals("1234,568", edt.getText());
                    press(edt, KeyCode.ENTER);
                    assertEquals(amount, tbl.currentRow().get(colAmount));
                    edt = edit(grid, 0);
                    edt.setText("23,125");
                    press(edt, KeyCode.TAB);
                    assertEquals(new BigDecimal("23.125"), tbl.currentRow().get(colAmount));
                    edt = edit(grid, 1);
                    for (String invalid : List.of("", "2,5", "9223372036854775808", "oops")) {
                        edt.setText(invalid);
                        press(edt, KeyCode.ENTER);
                        assertEquals(1L, tbl.currentRow().get(colQty));
                        assertNotNull(grid.getEditingCell());
                        assertEquals(invalid, edt.getText());
                    }
                    edt.setText("9223372036854775807");
                    press(edt, KeyCode.ENTER);
                    assertEquals(Long.MAX_VALUE, tbl.currentRow().get(colQty));
                    edt = edit(grid, 0);
                    edt.clear();
                    press(edt, KeyCode.ENTER);
                    assertNull(tbl.currentRow().get(colAmount));
                } finally {
                    stage.close();
                }
            }
            return null;
        });
    }
    /** Field flags prevent clearing a nullable value in generated editors. */
    @Test
    void rejectsBlankRequiredDraft() throws Exception {
        onFx(() -> {
            var tbl = new MemTable("Items");
            tbl.addColumn(new DataColumn<>("Name", String.class));
            tbl.loadRow("Original");
            var table = new TableDef();
            table.addString("Name").addFlags(FieldFlags.Required);
            var grid = new TableView<DataRow>();
            try (var binder = GridBinder.bindEditableGrid(grid, tbl.dataView(), table)) {
                var stage = show(grid, new Button());
                try {
                    var edt = edit(grid, 0);
                    edt.setText("  ");
                    assertFalse(binder.applyPendingEdits());
                    assertEquals("Original", tbl.currentRow().get("Name"));
                    edt.setText("Changed");
                    assertTrue(binder.applyPendingEdits());
                    assertEquals("Changed", tbl.currentRow().get("Name"));
                } finally {
                    stage.close();
                }
            }
            return null;
        });
    }
    /** Rejects empty and overlong input, supports Escape and follows the original row after sorting. */
    @Test
    void editsSortedText() throws Exception {
        onFx(() -> {
            var tbl = new MemTable("Items");
            var colName = new DataColumn<>("Name", String.class);
            colName.setUnique(true);
            tbl.addColumn(colName);
            tbl.loadRow("Alpha");
            tbl.loadRow("Beta");
            var table = new TableDef();
            table.addString("Name", 6).setNullable(false);
            var grid = new TableView<DataRow>();
            try (var binder = GridBinder.bindEditableGrid(grid, tbl.dataView(), table)) {
                grid.getSortOrder().add(grid.getColumns().getFirst());
                var stage = show(grid, new Button());
                try {
                    var row = tbl.currentRow();
                    var edt = edit(grid, 0);
                    for (String text : List.of("   ", "Too long")) {
                        edt.setText(text);
                        press(edt, KeyCode.TAB);
                        assertNotNull(grid.getEditingCell());
                        assertEquals("Alpha", row.get(colName));
                        assertEquals(text, edt.getText());
                    }
                    press(edt, KeyCode.ESCAPE);
                    assertNull(grid.getEditingCell());
                    edt = edit(grid, 0);
                    edt.setText("Beta");
                    press(edt, KeyCode.ENTER);
                    assertEquals("Alpha", row.get(colName));
                    assertEquals("Beta", edt.getText());
                    assertNotNull(grid.getEditingCell());
                    edt.setText("Zeta");
                    press(edt, KeyCode.ENTER);
                    assertEquals("Zeta", row.get(colName));
                    assertSame(row, tbl.currentRow());
                    assertSame(row, grid.getSelectionModel().getSelectedItem());
                    assertEquals(1, grid.getSelectionModel().getSelectedIndex());
                    assertEquals("Beta", grid.getItems().getFirst().get(colName));
                } finally {
                    stage.close();
                }
            }
            return null;
        });
    }

    //  ● Dates and flags
    /** Uses custom date edit patterns and the existing partial-date rules. */
    @Test
    void editsDates() throws Exception {
        onFx(() -> {
            var tbl = new MemTable("Items");
            var colDate = new DataColumn<>("Due", LocalDate.class);
            tbl.addColumn(colDate);
            var date = LocalDate.of(2028, 2, 29);
            tbl.loadRow(date);
            var table = new TableDef();
            table.addDate("Due").setEditFormat("dd/MM/yyyy").setDisplayFormat("yyyy-MM-dd");
            var grid = new TableView<DataRow>();
            try (var binder = GridBinder.bindEditableGrid(grid, tbl.dataView(), table)) {
                var stage = show(grid, new Button());
                try {
                    var edt = edit(grid, 0);
                    assertEquals("29/02/2028", edt.getText());
                    edt.setText("31/02/2027");
                    press(edt, KeyCode.ENTER);
                    assertEquals(date, tbl.currentRow().get(colDate));
                    assertNotNull(grid.getEditingCell());
                    edt.setText("25/12/2030");
                    press(edt, KeyCode.ENTER);
                    assertEquals(LocalDate.of(2030, 12, 25), tbl.currentRow().get(colDate));
                    edt = edit(grid, 0);
                    edt.setText("2030-03");
                    press(edt, KeyCode.ENTER);
                    assertEquals(LocalDate.of(2030, 3, 1), tbl.currentRow().get(colDate));
                } finally {
                    stage.close();
                }
            }
            return null;
        });
    }
    /** Writes native Boolean and integral flags using the column's storage type. */
    @Test
    void togglesTypedFlags() throws Exception {
        onFx(() -> {
            var tbl = new MemTable("Items");
            var colActive = new DataColumn<>("Active", Boolean.class);
            var colArchived = new DataColumn<>("Archived", Long.class);
            var colLocked = new DataColumn<>("Locked", Integer.class);
            tbl.addColumn(colActive);
            tbl.addColumn(colArchived);
            tbl.addColumn(colLocked);
            tbl.loadRow(false, -5L, 7);
            var table = new TableDef();
            table.addInteger("Locked").setFlags(FieldFlags.Boolean, FieldFlags.ReadOnlyUI);
            var select = new SelectDef().setColumnType("Archived", DataColumnType.Boolean);
            var grid = new TableView<DataRow>();
            try (var binder = GridBinder.bindEditableGrid(grid, tbl.dataView(), select, table)) {
                var stage = show(grid, new Button());
                try {
                    for (var column : grid.getColumns()) {
                        grid.getSelectionModel().clearAndSelect(0, column);
                        press(grid, KeyCode.SPACE);
                    }
                    assertTrue(tbl.currentRow().get(colActive));
                    assertEquals(0L, tbl.currentRow().get(colArchived));
                    assertEquals(7, tbl.currentRow().get(colLocked));
                    grid.getSelectionModel().clearAndSelect(0, grid.getColumns().get(1));
                    press(grid, KeyCode.SPACE);
                    assertEquals(1L, tbl.currentRow().get(colArchived));
                } finally {
                    stage.close();
                }
            }
            return null;
        });
    }

    //  ● Pending edits
    /** Save checks the active draft, while Cancel leaves all earlier accepted changes intact. */
    @Test
    void appliesAndCancelsCellDrafts() throws Exception {
        onFx(() -> {
            var tbl = new MemTable("Items");
            var col = new DataColumn<>("Qty", Integer.class);
            tbl.addColumn(col);
            tbl.loadRow(1);
            var grid = new TableView<DataRow>();
            var binder = GridBinder.bindEditableGrid(grid, tbl.dataView());
            var stage = show(grid, new Button());
            try (binder) {
                assertTrue(binder.applyPendingEdits());
                binder.cancelPendingEdits();
                var edt = edit(grid, 0);
                edt.setText("bad");
                assertFalse(binder.applyPendingEdits());
                assertEquals("bad", edt.getText());
                assertEquals(1, tbl.currentRow().get(col));
                edt.setText("8");
                assertTrue(binder.applyPendingEdits());
                assertNull(grid.getEditingCell());
                assertEquals(8, tbl.currentRow().get(col));
                edit(grid, 0).setText("9");
                binder.cancelPendingEdits();
                assertNull(grid.getEditingCell());
                assertEquals(8, tbl.currentRow().get(col));
                edit(grid, 0).setText("10");
                binder.applyPendingEdit();
                assertEquals(10, tbl.currentRow().get(col));
                edit(grid, 0).setText("11");
            } finally {
                stage.close();
            }
            assertEquals(10, tbl.currentRow().get(col));
            assertThrows(IllegalStateException.class, binder::applyPendingEdits);
            assertThrows(IllegalStateException.class, binder::cancelPendingEdits);
            return null;
        });
    }
    /** A failed draft vetoes view navigation, filtering away the row and sorting. */
    @Test
    void protectsDraftAcrossViewChanges() throws Exception {
        onFx(() -> {
            var tbl = new MemTable("Items");
            var col = new DataColumn<>("Qty", Integer.class);
            tbl.addColumn(col);
            tbl.loadRow(1);
            tbl.loadRow(2);
            var ds = tbl.dataView();
            var grid = new TableView<DataRow>();
            try (var binder = GridBinder.bindEditableGrid(grid, ds)) {
                var stage = show(grid, new Button());
                try {
                    var first = ds.current();
                    var edt = edit(grid, 0);
                    edt.setText("bad");
                    ds.next();
                    assertSame(first, ds.current());
                    ds.setRowFilter("Qty > 1");
                    assertEquals("", ds.rowFilter());
                    assertFalse(ds.sort((a, b) -> b.get(col).compareTo(a.get(col))));
                    grid.getSelectionModel().clearAndSelect(1, grid.getColumns().getFirst());
                    grid.applyCss();
                    grid.layout();
                    assertSame(first, grid.getSelectionModel().getSelectedItem());
                    assertEquals(0, grid.getFocusModel().getFocusedIndex());
                    assertEquals("bad", edt.getText());
                    assertNotNull(grid.getEditingCell());
                    edt.setText("3");
                    ds.next();
                    assertEquals(3, first.get(col));
                    assertEquals(2, ds.current().get(col));
                    assertNull(grid.getEditingCell());
                    edit(grid, 0).setText("5");
                    assertTrue(ds.sort((a, b) -> b.get(col).compareTo(a.get(col))));
                    assertEquals(5, ds.current().get(col));
                    assertSame(ds.current(), grid.getItems().getFirst());
                    ds.setRowFilter("Qty > 1");
                    var edited = ds.current();
                    var draft = edit(grid, 0);
                    draft.setText("0");
                    press(draft, KeyCode.TAB);
                    assertEquals(0, edited.get(col));
                    assertSame(first, ds.current());
                    assertSame(first, grid.getSelectionModel().getSelectedItem());
                } finally {
                    stage.close();
                }
            }
            return null;
        });
    }
    /** Tab includes read-only columns, skips hidden columns and respects the row boundaries. */
    @Test
    void navigatesVisibleCells() throws Exception {
        onFx(() -> {
            var tbl = new MemTable("Items");
            for (var name : List.of("Qty", "Hidden", "Locked", "Price")) {
                tbl.addColumn(new DataColumn<>(name, Integer.class));
            }
            tbl.loadRow(1, 2, 3, 4);
            tbl.loadRow(5, 6, 7, 8);
            var grid = new TableView<DataRow>();
            var layout = tbl.columns().stream().map(GridColumnDef::from).toList();
            layout.get(1).setVisibleIndex(-1);
            layout.get(2).setReadOnly(true);
            try (var binder = GridBinder.bindEditableGrid(grid, tbl.dataView(), layout)) {
                var stage = show(grid, new Button());
                try {
                    var focus = grid.getFocusModel();
                    var edt = edit(grid, 0);
                    edt.setText("19");
                    press(edt, KeyCode.TAB);
                    assertEquals(19, tbl.currentRow().get("Qty"));
                    assertEquals("Locked", focus.getFocusedCell().getTableColumn().getId());
                    press(grid, KeyCode.F2);
                    assertNull(grid.getEditingCell());
                    press(grid, KeyCode.END);
                    press(grid, KeyCode.TAB);
                    assertEquals("Price", focus.getFocusedCell().getTableColumn().getId());
                    assertEquals(0, focus.getFocusedIndex());
                    edt = edit(grid, 2);
                    edt.setText("12");
                    edt.fireEvent(new KeyEvent(KeyEvent.KEY_PRESSED, "", "", KeyCode.TAB, true, false, false, false));
                    assertEquals(12, tbl.currentRow().get("Price"));
                    assertEquals("Locked", focus.getFocusedCell().getTableColumn().getId());
                    press(grid, KeyCode.DOWN);
                    assertEquals(1, focus.getFocusedIndex());
                    assertEquals("Locked", focus.getFocusedCell().getTableColumn().getId());
                    press(grid, KeyCode.HOME);
                    press(grid, KeyCode.LEFT);
                    assertSame(grid.getColumns().getFirst(), focus.getFocusedCell().getTableColumn());
                    assertEquals(5, tbl.currentRow().get("Qty"));
                } finally {
                    stage.close();
                }
            }
            return null;
        });
    }

    //  ● Focus changes
    /** Preserves invalid input when focus leaves the cell and posts a corrected draft. */
    @Test
    void protectsInvalidDraftOnFocusLoss() throws Exception {
        var tbl = new MemTable("Items");
        var colQty = new DataColumn<>("Qty", Integer.class);
        var grid = onFx(TableView<DataRow>::new);
        var btnSave = onFx(Button::new);
        var binder = onFx(() -> {
            tbl.addColumn(colQty);
            tbl.loadRow(1);
            return GridBinder.bindEditableGrid(grid, tbl.dataView());
        });
        var stage = onFx(() -> show(grid, btnSave));
        try {
            awaitFx(stage::isFocused, "Window did not receive focus");
            var edt = onFx(() -> edit(grid, 0));
            awaitFx(edt::isFocused, "Editor did not receive focus");
            onFx(() -> {
                edt.setText("bad");
                btnSave.requestFocus();
                assertTrue(btnSave.isFocused());
                assertFalse(binder.applyPendingEdits());
                assertNotNull(grid.getEditingCell());
                assertEquals("bad", edt.getText());
                assertEquals(1, tbl.currentRow().get(colQty));
                edt.requestFocus();
                edt.setText("9");
                btnSave.requestFocus();
                assertEquals(9, tbl.currentRow().get(colQty));
                assertNull(grid.getEditingCell());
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

    //  ● Lookups
    /** Selection alone updates snapshots, even when a sort repositions the edited row. */
    @Test
    void editsLookupSnapshots() throws Exception {
        onFx(() -> {
            var tbl = new MemTable("Customers");
            var colKey = new DataColumn<>("CountryId", Long.class);
            tbl.addColumn(colKey);
            tbl.addColumn(new DataColumn<>("Code", String.class));
            tbl.loadRow(10L, "Historical");
            tbl.loadRow(99L, "Old");
            var table = new TableDef();
            table.addInteger("CountryId").setLookupSource("countries");
            table.addJoin("CountryId", "Country", "C");
            table.addString("Code").setSnapshotOf("C.Code");
            var grid = new TableView<DataRow>();
            var sources = Map.of("Countries", LookupSourceBindingTest.countries("Country"));
            var layout = tbl.columns().stream().map(GridColumnDef::from).toList();
            try (var binder = GridBinder.bindEditableGrid(grid, tbl.dataView(), null, table, layout,
                    Locale.US, true, sources)) {
                var stage = show(grid, new Button());
                try {
                    var row = tbl.currentRow();
                    assertFalse(grid.getColumns().getLast().isEditable());
                    ComboBox<?> cbo = editor(grid, 0, ComboBox.class);
                    assertEquals("Greece", cbo.getValue().toString());
                    cbo.getSelectionModel().select(2);
                    press(cbo, KeyCode.ESCAPE);
                    assertEquals(10L, row.get(colKey));
                    assertEquals("Historical", row.get("Code"));
                    cbo = editor(grid, 0, ComboBox.class);
                    cbo.getSelectionModel().select(2);
                    binder.cancelPendingEdits();
                    assertNull(grid.getEditingCell());
                    assertEquals("Historical", row.get("Code"));
                    assertEquals(10L, row.get(colKey));
                    grid.getSortOrder().add(grid.getColumns().getFirst());
                    assertEquals(99L, grid.getItems().getFirst().get(colKey));
                    assertSame(row, tbl.currentRow());
                    cbo = editor(grid, 0, ComboBox.class);
                    cbo.getSelectionModel().select(2);
                    cbo.hide();
                    assertEquals(20L, row.get(colKey));
                    assertEquals("IT", row.get("Code"));
                    cbo = editor(grid, 0, ComboBox.class);
                    cbo.getSelectionModel().select(0);
                    assertTrue(binder.applyPendingEdits());
                    assertNull(row.get(colKey));
                    assertNull(row.get("Code"));
                    assertSame(row, grid.getItems().getFirst());
                    tbl.dataView().last();
                    cbo = editor(grid, 0, ComboBox.class);
                    assertNull(cbo.getValue());
                    press(cbo, KeyCode.ENTER);
                    assertEquals(99L, tbl.currentRow().get(colKey));
                    assertEquals("Old", tbl.currentRow().get("Code"));
                } finally {
                    stage.close();
                }
            }
            return null;
        });
    }
    /** Excludes null choices for required keys and honors explicit read-only metadata. */
    @Test
    void restrictsLookupChoices() throws Exception {
        onFx(() -> {
            var tbl = new MemTable("Sales");
            var col = new DataColumn<>("CountryId", Integer.class);
            col.setAllowDbNull(false);
            tbl.addColumn(col);
            tbl.loadRow(10);
            var grid = new TableView<DataRow>();
            var def = GridColumnDef.from(col).setLookupSource("Countries");
            var sources = Map.of("Countries", LookupSourceBindingTest.countries("Country"));
            try (var binder = GridBinder.bindEditableGrid(grid, tbl.dataView(), null, null, List.of(def),
                    Locale.US, true, sources)) {
                var stage = show(grid, new Button());
                try {
                    ComboBox<?> cbo = editor(grid, 0, ComboBox.class);
                    assertEquals(2, cbo.getItems().size());
                    press(cbo, KeyCode.ESCAPE);
                } finally {
                    stage.close();
                }
            }
            def.setReadOnly(true);
            try (var binder = GridBinder.bindEditableGrid(grid, tbl.dataView(), null, null, List.of(def),
                    Locale.US, true, sources)) {
                assertFalse(grid.getColumns().getFirst().isEditable());
            }
            return null;
        });
    }

    /** Resolves a registered lookup and allows correction after a duplicate key is rejected. */
    @Test
    void editsRegisteredLookup() throws Exception {
        onFx(() -> {
            TypeStore.register(GridPriority.class);
            var tbl = new MemTable("Tasks");
            var col = new DataColumn<>("Priority", Long.class);
            col.setUnique(true);
            tbl.addColumn(col);
            tbl.loadRow(1L);
            tbl.loadRow(0L);
            var grid = new TableView<DataRow>();
            var table = new TableDef();
            table.addInteger("Priority").setLookupSource("fxgridpriority");
            var def = DataRegistry.addLookup("FxGridPriority").setEnumTypeName(GridPriority.class.getName());
            try (var binder = GridBinder.bindEditableGrid(grid, tbl.dataView(), table)) {
                var stage = show(grid, new Button());
                try {
                    ComboBox<?> cbo = editor(grid, 0, ComboBox.class);
                    assertEquals("Urgent", cbo.getValue().toString());
                    cbo.getSelectionModel().select(0);
                    press(cbo, KeyCode.ENTER);
                    assertEquals(1L, tbl.currentRow().get(col));
                    assertNotNull(grid.getEditingCell());
                    cbo.getSelectionModel().select(1);
                    press(cbo, KeyCode.ENTER);
                    assertNull(grid.getEditingCell());
                } finally {
                    stage.close();
                }
            } finally {
                DataRegistry.lookups().remove(def);
            }
            return null;
        });
    }

    //  ● Date and time
    /** Posts one part at a time without truncating the other part of a timestamp. */
    @Test
    void editsSeparateDateAndTime() throws Exception {
        onFx(() -> {
            var tbl = new MemTable("Events");
            var col = new DataColumn<>("Starts", LocalDateTime.class);
            tbl.addColumn(col);
            var original = LocalDateTime.parse("2026-03-05T07:08:09.123456789");
            tbl.loadRow(original);
            var table = new TableDef();
            table.addDateTime("Starts").setDateTimeDisplayMode(DateTimeDisplayMode.SeparateDateAndTime);
            var grid = new TableView<DataRow>();
            try (var binder = GridBinder.bindEditableGrid(grid, tbl.dataView(), table)) {
                var stage = show(grid, new Button());
                try {
                    var row = tbl.currentRow();
                    press(edit(grid, 1), KeyCode.ENTER);
                    assertEquals(original, row.get(col));
                    var edt = edit(grid, 0);
                    edt.setText("2026-03-06");
                    press(edt, KeyCode.ENTER);
                    assertEquals(original.plusDays(1), row.get(col));
                    edt = edit(grid, 1);
                    edt.setText("25:10");
                    press(edt, KeyCode.ENTER);
                    assertEquals(original.plusDays(1), row.get(col));
                    edt.setText("15:16:17");
                    press(edt, KeyCode.ENTER);
                    assertEquals(LocalDateTime.parse("2026-03-06T15:16:17"), row.get(col));
                    edt = edit(grid, 0);
                    edt.clear();
                    press(edt, KeyCode.ENTER);
                    assertNull(row.get(col));
                    edt = edit(grid, 1);
                    edt.setText("13:59");
                    press(edt, KeyCode.ENTER);
                    assertEquals(LocalDateTime.parse("2000-01-01T13:59"), row.get(col));
                    edt = edit(grid, 1);
                    edt.clear();
                    press(edt, KeyCode.ENTER);
                    assertNull(row.get(col));
                    edt = edit(grid, 0);
                    edt.setText("2026-12-23");
                    press(edt, KeyCode.ENTER);
                    assertEquals(LocalDateTime.parse("2026-12-23T00:00"), row.get(col));
                } finally {
                    stage.close();
                }
            }
            return null;
        });
    }
    /** Uses custom combined input and canonical values for single-part editors. */
    @Test
    void editsTimestampModes() throws Exception {
        onFx(() -> {
            var tbl = new MemTable("Events");
            var table = new TableDef();
            for (String name : List.of("Starts", "Day", "Clock")) {
                tbl.addColumn(new DataColumn<>(name, LocalDateTime.class));
            }
            table.addDateTime("Starts").setEditFormat("dd/MM/yyyy HH:mm:ss");
            table.addDateTime("Day").setDateTimeDisplayMode(DateTimeDisplayMode.DateOnly);
            table.addDateTime("Clock").setDateTimeDisplayMode(DateTimeDisplayMode.TimeOnly);
            var original = LocalDateTime.parse("2026-12-23T09:10:11");
            tbl.loadRow(original, original, original);
            var grid = new TableView<DataRow>();
            try (var binder = GridBinder.bindEditableGrid(grid, tbl.dataView(), table)) {
                var stage = show(grid, new Button());
                try {
                    var edt = edit(grid, 0);
                    assertEquals("23/12/2026 09:10:11", edt.getText());
                    edt.setText("24/12/2026 09:10:11");
                    press(edt, KeyCode.ENTER);
                    assertEquals(original.plusDays(1), tbl.currentRow().get("Starts"));
                    edt = edit(grid, 1);
                    edt.setText("2026-12-24");
                    press(edt, KeyCode.ENTER);
                    assertEquals(LocalDateTime.parse("2026-12-24T00:00"), tbl.currentRow().get("Day"));
                    edt = edit(grid, 2);
                    edt.setText("16:40");
                    press(edt, KeyCode.ENTER);
                    assertEquals(LocalDateTime.parse("2000-01-01T16:40"), tbl.currentRow().get("Clock"));
                } finally {
                    stage.close();
                }
            }
            return null;
        });
    }
}
