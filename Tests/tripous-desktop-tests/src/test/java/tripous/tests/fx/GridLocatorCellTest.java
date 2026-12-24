/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.tests.fx;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.TableView;
import javafx.scene.control.TextField;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.stage.Popup;
import javafx.stage.Stage;
import javafx.stage.Window;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tripous.data.DataColumn;
import tripous.data.DataFieldType;
import tripous.data.DataMode;
import tripous.data.DataRegistry;
import tripous.data.DataRow;
import tripous.data.Db;
import tripous.data.DbConfig;
import tripous.data.DbConnectionInfo;
import tripous.data.DbSchemas;
import tripous.data.FieldDef;
import tripous.data.FieldFlags;
import tripous.data.LocatorDef;
import tripous.data.MemTable;
import tripous.data.ModuleDef;
import tripous.data.SqlStore;
import tripous.desktop.fx.GridCellEditEvent;
import tripous.desktop.fx.ItemPage;
import tripous.desktop.fx.Ui;
import tripous.desktop.fx.ReferenceMenuActionType;

import static org.junit.jupiter.api.Assertions.*;

/** Exercises projected locator columns with a real JavaFX grid and a local SQLite source. */
class GridLocatorCellTest extends FxTest {
    private final DbConnectionInfo connection = new DbConnectionInfo();
    private final String previous = DbConfig.defaultConnectionName();
    private final ModuleDef def = new ModuleDef();
    private LocatorDef locator;
    private FieldDef reference;
    private UiItemDetailsTest.Source source;
    private MemTable tbl;
    private DataRow first;
    private DataRow second;
    private ItemPage page;
    private TableView<DataRow> grid;
    private Stage stage;

    //  ● Fixture
    /** Defines two visible result fields, a hidden mapping and an ordinary column. */
    @BeforeEach
    void prepare(@TempDir Path directory) throws Exception {
        connection.setName("GridLocator." + UUID.randomUUID());
        connection.setConnectionString("Database=" + directory.resolve("products.db"));
        Db.connections().add(connection);
        DbConfig.setDefaultConnectionName(connection.name());
        var store = new SqlStore(connection);
        store.execSql("create table Product(Id integer primary key, Code text, Name text, Unit text)");
        store.execSql("insert into Product values(10,'RED','Apple','kg'),(20,'GREEN','Red','box')");
        locator = DataRegistry.addLocator("Products" + UUID.randomUUID());
        locator.setSource("Product").setOrderBy("Id").setMinimumSearchLength(1);
        locator.add("Id", DataFieldType.Integer);
        locator.addFields("Code", "Name", "Unit");
        locator.addSearchFields("Name", "Code");
        locator.addResultFields("Id", "Code", "Name", "Unit");
        locator.addListVisibleFields("Name", "Code");
        def.table().setName("Orders");
        var lines = def.table().addDetail("Lines", "Id", "OrderId");
        reference = lines.addInt64("ProductId").setLocator(locator.name());
        var product = lines.addJoin("ProductId", "Product", "P");
        product.addString("Code").setTitleKey("Product Code");
        product.addString("Name");
        product.addString("Unit");
        lines.addString("ProductName").setSnapshotOf("P.Name").setTitleKey("Description");
        lines.addString("Unit").setSnapshotOf("P.Unit").setFlags(FieldFlags.Hidden);
        lines.addInteger("Qty");
        source = new UiItemDetailsTest.Source(def);
        tbl = source.getTable("Lines");
        tbl.addColumn(new DataColumn<>("ProductId", Long.class));
        tbl.addColumn(new DataColumn<>("ProductName", String.class));
        tbl.addColumn(new DataColumn<>("P__Code", String.class));
        tbl.addColumn(new DataColumn<>("Unit", String.class));
        tbl.addColumn(new DataColumn<>("Qty", Integer.class));
        first = tbl.loadRow(1L, "Old", "ABC?", "old", 2);
        second = tbl.loadRow(2L, "Other", "XYZ", "each", 3);
    }
    /** Builds the page after the test has configured any restrictions. */
    private void open() throws Exception {
        onFx(() -> {
            page = new ItemPage();
            page.context().bindDataSource(def, source);
            page.bind();
            grid = page.getDetailInfo("Lines").grid();
            stage = new Stage();
            stage.setScene(new Scene(page, 850, 600));
            stage.show();
            return null;
        });
    }
    /** Releases the page, work tables and private database registration. */
    @AfterEach
    void close() throws Exception {
        try {
            onFx(() -> {
                if (page != null) {
                    page.close();
                }
                if (stage != null) {
                    stage.close();
                }
                source.close();
                return null;
            });
        } finally {
            DataRegistry.locators().remove(locator);
            DbConfig.setDefaultConnectionName(previous);
            Db.connections().remove(connection.name());
            DbSchemas.remove(connection.name());
        }
    }
    /** Enters a term through the actual cell and allows the queued request to finish. */
    private void search(int column, String term) throws Exception {
        onFx(() -> {
            var edt = EditableGridTest.editor(grid, column, TextField.class);
            edt.setText(term);
            return null;
        });
        onFx(() -> null);
    }
    /** Returns the visible popup grid for this fixture. */
    private TableView<?> popupGrid() {
        return Window.getWindows().stream().filter(Popup.class::isInstance).map(Popup.class::cast)
                .filter(popup -> popup.getOwnerWindow() == stage && popup.isShowing())
                .map(popup -> (TableView<?>) popup.getContent().getFirst()).findFirst().orElse(null);
    }

    //  ● Projection
    /** The key becomes two mapped fields in plan order without duplicate snapshots. */
    @Test
    void projectsColumns() throws Exception {
        open();
        onFx(() -> {
            page.applyIdColumnsVisible(false);
            assertEquals(List.of("P__Code", "ProductName", "Qty"),
                    grid.getVisibleLeafColumns().stream().map(col -> col.getId()).toList());
            assertEquals("Product Code", grid.getColumns().getFirst().getText());
            assertEquals("Description", grid.getColumns().get(1).getText());
            assertEquals("ABC?", grid.getColumns().getFirst().getCellData(0));
            assertEquals("Old", grid.getColumns().get(1).getCellData(0));
            second.set("ProductName", "Apple");
            grid.getSortOrder().add(grid.getColumns().get(1));
            assertSame(first, grid.getItems().getLast());
            return null;
        });
    }
    /** Both projections follow the reference's edit mode and the page lock. */
    @Test
    void followsReferencePolicy() throws Exception {
        reference.setFlags(FieldFlags.ReadOnlyEdit);
        open();
        onFx(() -> {
            assertFalse(grid.getColumns().getFirst().isEditable());
            assertFalse(grid.getColumns().get(1).isEditable());
            source.changeMode(DataMode.Insert);
            page.refresh();
            assertTrue(grid.getColumns().getFirst().isEditable());
            assertTrue(grid.getColumns().get(1).isEditable());
            page.setReadOnly(true);
            assertFalse(grid.getColumns().get(1).isEditable());
            page.setReadOnly(false);
            assertTrue(grid.getColumns().get(1).isEditable());
            return null;
        });
    }
    /** A locked reference cannot be edited through a writable display column. */
    @Test
    void honorsStorageLock() throws Exception {
        tbl.findColumn("ProductId").setReadOnly(true);
        open();
        onFx(() -> {
            assertFalse(grid.getColumns().getFirst().isEditable());
            assertFalse(grid.getColumns().get(1).isEditable());
            return null;
        });
    }

    /** A locator without an eligible visible projection falls back to its locked key. */
    @Test
    void fallsBackToKey() throws Exception {
        locator.listVisibleFields().clear();
        locator.addListVisibleFields("Unit");
        open();
        onFx(() -> {
            assertEquals(List.of("ProductId", "Qty"), grid.getColumns().stream().map(col -> col.getId()).toList());
            assertFalse(grid.getColumns().getFirst().isEditable());
            return null;
        });
    }
    /** A local mapped value appears only once, even when declared before the reference. */
    @Test
    void reusesEarlierDisplayField() throws Exception {
        var lines = reference.tableDef();
        var local = lines.addString("Local");
        lines.fields().remove(local);
        lines.fields().add(0, local);
        reference.setFlags(FieldFlags.ReadOnlyUI);
        locator.add("Local");
        locator.addResultFields("Local");
        locator.addListVisibleFields("Local");
        tbl.addColumn(new DataColumn<>("Local", String.class));
        open();
        onFx(() -> {
            assertEquals(List.of("Local", "P__Code", "ProductName", "Qty"),
                    grid.getColumns().stream().map(col -> col.getId()).toList());
            assertFalse(grid.getColumns().getFirst().isEditable());
            assertTrue(grid.getColumns().getLast().isEditable());
            return null;
        });
    }

    //  ● Search
    /** The same term identifies different products in Code and Name. */
    @Test
    void searchesBySourceField() throws Exception {
        open();
        search(0, "RED?");
        onFx(() -> {
            assertEquals(10L, first.get("ProductId"));
            assertEquals("Apple", first.get("ProductName"));
            assertEquals("kg", first.get("Unit"));
            assertNull(grid.getEditingCell());
            return null;
        });
        search(1, "Red?");
        onFx(() -> {
            assertEquals(20L, first.get("ProductId"));
            assertEquals("GREEN", first.get("P__Code"));
            assertEquals("Red", first.get("ProductName"));
            assertEquals("box", first.get("Unit"));
            assertEquals("Other", second.get("ProductName"));
            return null;
        });
    }

    //  ● Local result filters
    /** Sorts the local projection without changing the locator result order. */
    private static <T> void sortByCode(TableView<T> grid) {
        grid.getSortOrder().add(grid.getColumns().get(1));
    }
    /** Focuses the actual column editor and sends a filter command. */
    static TextField filter(TableView<?> grid, int index, String value, KeyCode code) {
        var edt = (TextField) grid.getColumns().get(index).getGraphic().lookup(".grid-column-filter");
        edt.requestFocus();
        assertSame(edt, grid.getScene().getFocusOwner());
        edt.setText(value);
        press(edt, code, false);
        assertSame(grid, grid.getScene().getFocusOwner());
        return edt;
    }
    /** Enter cannot accept a result until the user highlights a visible row. */
    private void checkUnselected(TableView<?> choices) {
        assertTrue(choices.getSelectionModel().isEmpty());
        choices.fireEvent(new KeyEvent(KeyEvent.KEY_PRESSED, "", "", KeyCode.ENTER,
                false, false, false, false));
        assertSame(choices, popupGrid());
        assertTrue(choices.getSelectionModel().isEmpty());
        assertEquals(1L, first.get("ProductId"));
    }
    /** A single remaining match must not silently replace the filtered-out selection. */
    @Test
    void requiresSelectionAfterFiltering() throws Exception {
        boolean previous = Ui.settings().showLocatorGridFilterPanel();
        try {
            Ui.settings().setShowLocatorGridFilterPanel(true);
            open();
            search(1, "?");
            onFx(() -> {
                var choices = popupGrid();
                assertEquals(0, choices.getSelectionModel().getSelectedIndex());
                filter(choices, 0, "Red", KeyCode.ENTER);
                assertEquals(1, choices.getItems().size());
                checkUnselected(choices);
                filter(choices, 0, "", KeyCode.DELETE);
                assertEquals(2, choices.getItems().size());
                checkUnselected(choices);
                choices.getSelectionModel().clearAndSelect(1);
                var selected = choices.getSelectionModel().getSelectedItem();
                filter(choices, 0, "Red", KeyCode.ENTER);
                assertSame(selected, choices.getSelectionModel().getSelectedItem());
                assertEquals(0, choices.getSelectionModel().getSelectedIndex());
                choices.fireEvent(new KeyEvent(KeyEvent.KEY_PRESSED, "", "", KeyCode.ENTER,
                        false, false, false, false));
                assertNull(popupGrid());
                assertEquals(20L, first.get("ProductId"));
                return null;
            });
        } finally {
            Ui.settings().setShowLocatorGridFilterPanel(previous);
        }
    }
    /** Combines filters without querying SQLite again or assigning a key until the row is accepted. */
    @Test
    void filtersPopupLocally() throws Exception {
        boolean previous = Ui.settings().showLocatorGridFilterPanel();
        try {
            Ui.settings().setShowLocatorGridFilterPanel(true);
            open();
            search(1, "?");
            new SqlStore(connection).execSql("delete from Product");
            onFx(() -> {
                var choices = popupGrid();
                choices.applyCss();
                choices.layout();
                assertEquals(2, choices.lookupAll(".grid-column-filter").size());
                sortByCode(choices);
                assertEquals("GREEN", choices.getColumns().get(1).getCellData(0));
                filter(choices, 0, "pP", KeyCode.ENTER);
                assertEquals(1, choices.getItems().size());
                assertEquals("Apple", choices.getColumns().getFirst().getCellData(0));
                var edt = filter(choices, 0, "Red", KeyCode.ESCAPE);
                assertEquals("pP", edt.getText());
                assertEquals(1, choices.getItems().size());
                filter(choices, 1, "g*e%n", KeyCode.ENTER);
                assertTrue(choices.getItems().isEmpty());
                checkUnselected(choices);
                filter(choices, 0, "", KeyCode.DELETE);
                assertEquals("Red", choices.getColumns().getFirst().getCellData(0));
                checkUnselected(choices);
                choices.getSelectionModel().clearAndSelect(0);
                choices.fireEvent(new KeyEvent(KeyEvent.KEY_PRESSED, "", "", KeyCode.ENTER,
                        false, false, false, false));
                assertNull(popupGrid());
                assertEquals(20L, first.get("ProductId"));
                return null;
            });
        } finally {
            Ui.settings().setShowLocatorGridFilterPanel(previous);
        }
    }
    /** Compares numeric values, rejects bad operands and resets filters on reopening. */
    @Test
    void comparesTypedValues() throws Exception {
        boolean previous = Ui.settings().showLocatorGridFilterPanel();
        try {
            Ui.settings().setShowLocatorGridFilterPanel(true);
            locator.addListVisibleFields("Id");
            open();
            search(1, "?");
            onFx(() -> {
                var choices = popupGrid();
                filter(choices, 2, ">9", KeyCode.ENTER);
                assertEquals(2, choices.getItems().size());
                filter(choices, 2, "<=10", KeyCode.ENTER);
                assertEquals(1, choices.getItems().size());
                filter(choices, 2, ">=invalid", KeyCode.ENTER);
                assertTrue(choices.getItems().isEmpty());
                filter(choices, 2, "<>10", KeyCode.ENTER);
                assertEquals("Red", choices.getColumns().getFirst().getCellData(0));
                choices.fireEvent(new KeyEvent(KeyEvent.KEY_PRESSED, "", "", KeyCode.ESCAPE,
                        false, false, false, false));
                assertNull(popupGrid());
                assertEquals(1L, first.get("ProductId"));
                page.getDetailInfo("Lines").gridBinder().cancelPendingEdits();
                return null;
            });
            search(1, "?");
            onFx(() -> {
                assertEquals(2, popupGrid().getItems().size());
                return null;
            });
        } finally {
            Ui.settings().setShowLocatorGridFilterPanel(previous);
        }
    }

    //  ● Selection
    /** A popup selection updates only the original row when it leaves the filtered view. */
    @Test
    void selectsFromPopup() throws Exception {
        tbl.dataView().setRowFilter("ProductId < 10");
        open();
        search(1, "?");
        onFx(() -> {
            var choices = popupGrid();
            assertNotNull(choices);
            assertTrue(choices.lookupAll(".grid-column-filter").isEmpty());
            assertEquals(2, choices.getItems().size());
            choices.getSelectionModel().clearAndSelect(1);
            choices.fireEvent(new KeyEvent(KeyEvent.KEY_PRESSED, "", "", KeyCode.ENTER,
                    false, false, false, false));
            assertNull(popupGrid());
            assertEquals(20L, first.get("ProductId"));
            assertEquals("Red", first.get("ProductName"));
            assertSame(second, tbl.currentRow());
            assertEquals("Other", second.get("ProductName"));
            return null;
        });
    }
    /** Ending a cell edit before the queued search runs invalidates its request. */
    @Test
    void ignoresCancelledQuery() throws Exception {
        open();
        onFx(() -> {
            var edt = EditableGridTest.editor(grid, 1, TextField.class);
            edt.setText("Red?");
            grid.edit(-1, null);
            return null;
        });
        onFx(() -> {
            assertNull(popupGrid());
            assertEquals(1L, first.get("ProductId"));
            assertEquals("Old", first.get("ProductName"));
            return null;
        });
    }
    /** Stored punctuation and free text never assign a reference. A veto retains the original row. */
    @Test
    void rejectsUnselectedTextAndVeto() throws Exception {
        open();
        onFx(() -> {
            var edt = EditableGridTest.editor(grid, 0, TextField.class);
            assertEquals("ABC?", edt.getText());
            return null;
        });
        onFx(() -> {
            assertNull(popupGrid());
            grid.edit(-1, null);
            grid.addEventHandler(GridCellEditEvent.COMMITTING, event -> event.reject("Rejected"));
            return null;
        });
        search(0, "RED?");
        onFx(() -> {
            assertEquals(1L, first.get("ProductId"));
            assertEquals("Old", first.get("ProductName"));
            grid.edit(-1, null);
            var edt = EditableGridTest.editor(grid, 1, TextField.class);
            edt.setText("Unselected");
            grid.edit(-1, null);
            assertEquals("Old", first.get("ProductName"));
            return null;
        });
    }

    //  ● Reference commands
    /** An explicit clear releases the editor and all mapped values on the original work row. */
    @Test
    void clearsProjectedReference() throws Exception {
        open();
        onFx(() -> {
            var edt = EditableGridTest.editor(grid, 1, TextField.class);
            var btnMenu = assertInstanceOf(Button.class, edt.getParent().lookup(".locator-box-menu-button"));
            btnMenu.fire();
            var clear = ReferenceContextMenuTest.item(btnMenu, ReferenceMenuActionType.Clear);
            assertFalse(clear.isDisable());
            clear.fire();
            assertNull(grid.getEditingCell());
            assertNull(btnMenu.getContextMenu());
            assertNull(first.get("ProductId"));
            assertNull(first.get("P__Code"));
            assertNull(first.get("ProductName"));
            assertNull(first.get("Unit"));
            assertEquals("Other", second.get("ProductName"));
            return null;
        });
    }

    //  ● Pending edits and navigation
    /** Sends a navigation key to the editor without using the platform keyboard. */
    private static void press(TextField edt, KeyCode code, boolean shift) {
        edt.fireEvent(new KeyEvent(KeyEvent.KEY_PRESSED, "", "", code, shift, false, false, false));
    }
    /** An untouched locator posts without writing even when its stored text ends in a trigger. */
    @Test
    void leavesUnchangedDisplay() throws Exception {
        open();
        onFx(() -> {
            grid.addEventHandler(GridCellEditEvent.VALIDATING, event -> fail("Unexpected validation"));
            var edt = EditableGridTest.editor(grid, 0, TextField.class);
            press(edt, KeyCode.TAB, false);
            assertNull(grid.getEditingCell());
            assertSame(grid.getColumns().get(1), grid.getFocusModel().getFocusedCell().getTableColumn());
            edt = EditableGridTest.editor(grid, 1, TextField.class);
            press(edt, KeyCode.ENTER, false);
            assertNull(grid.getEditingCell());
            assertTrue(tbl.trySetCurrentRow(second));
            edt = EditableGridTest.editor(grid, 0, TextField.class);
            press(edt, KeyCode.TAB, true);
            assertSame(first, tbl.currentRow());
            assertSame(grid.getColumns().getLast(), grid.getFocusModel().getFocusedCell().getTableColumn());
            EditableGridTest.editor(grid, 0, TextField.class);
            assertTrue(page.applyPendingEdits());
            assertNull(grid.getEditingCell());
            assertEquals(1L, first.get("ProductId"));
            return null;
        });
    }
    /** A search term cannot replace a display field or clear the key on save or navigation. */
    @Test
    void blocksDraftUntilEscape() throws Exception {
        open();
        onFx(() -> {
            var edt = EditableGridTest.editor(grid, 1, TextField.class);
            edt.setText("Unselected");
            press(edt, KeyCode.TAB, false);
            assertNotNull(edt.getAccessibleHelp());
            assertFalse(page.applyPendingEdits());
            assertFalse(tbl.trySetCurrentRow(second));
            grid.getSelectionModel().clearAndSelect(1, grid.getColumns().getFirst());
            assertSame(first, tbl.currentRow());
            assertEquals("Unselected", edt.getText());
            assertNotNull(grid.getEditingCell());
            edt.clear();
            assertNull(edt.getAccessibleHelp());
            press(edt, KeyCode.ENTER, false);
            assertFalse(page.applyPendingEdits());
            press(edt, KeyCode.ESCAPE, false);
            assertNull(grid.getEditingCell());
            assertTrue(page.applyPendingEdits());
            assertEquals(1L, first.get("ProductId"));
            assertEquals("Old", first.get("ProductName"));
            return null;
        });
    }
    /** Cancelling through the binder invalidates a queued search as well as an open popup. */
    @Test
    void cancelsPendingSearch() throws Exception {
        open();
        onFx(() -> {
            var edt = EditableGridTest.editor(grid, 1, TextField.class);
            edt.setText("Red?");
            assertFalse(page.applyPendingEdits());
            page.getDetailInfo("Lines").gridBinder().cancelPendingEdits();
            return null;
        });
        search(1, "?");
        onFx(() -> {
            assertNotNull(popupGrid());
            assertFalse(page.applyPendingEdits());
            page.getDetailInfo("Lines").gridBinder().cancelPendingEdits();
            assertNull(popupGrid());
            assertNull(grid.getEditingCell());
            assertEquals(1L, first.get("ProductId"));
            return null;
        });
    }
    /** A dismissed popup keeps the term for correction. The next selection posts once. */
    @Test
    void correctsAfterPopupEscape() throws Exception {
        open();
        var edt = onFx(() -> {
            var field = EditableGridTest.editor(grid, 1, TextField.class);
            field.setText("?");
            return field;
        });
        onFx(() -> {
            assertNotNull(popupGrid());
            press(edt, KeyCode.ESCAPE, false);
            assertNull(popupGrid());
            assertNotNull(grid.getEditingCell());
            assertFalse(page.applyPendingEdits());
            edt.setText("Red?");
            assertFalse(page.applyPendingEdits());
            return null;
        });
        onFx(() -> {
            assertTrue(page.applyPendingEdits());
            assertNull(grid.getEditingCell());
            assertEquals(20L, first.get("ProductId"));
            assertEquals("Red", first.get("ProductName"));
            return null;
        });
    }
    /** Repeated navigation preserves a veto without repeating validation or losing its message. */
    @Test
    void preservesSelectionRejection() throws Exception {
        open();
        var attempts = new ArrayList<DataRow>();
        var edt = onFx(() -> {
            grid.addEventHandler(GridCellEditEvent.COMMITTING, event -> {
                attempts.add(event.row());
                if (attempts.size() == 1) {
                    event.reject("Rejected product");
                }
            });
            var field = EditableGridTest.editor(grid, 0, TextField.class);
            field.setText("RED?");
            return field;
        });
        onFx(() -> {
            assertEquals("Rejected product", edt.getAccessibleHelp());
            press(edt, KeyCode.TAB, false);
            assertFalse(page.applyPendingEdits());
            assertEquals("Rejected product", edt.getAccessibleHelp());
            assertEquals(List.of(first), attempts);
            assertEquals(1L, first.get("ProductId"));
            edt.setText("GREEN?");
            assertNull(edt.getAccessibleHelp());
            return null;
        });
        onFx(() -> {
            assertEquals(List.of(first, first), attempts);
            assertEquals(20L, first.get("ProductId"));
            assertNull(grid.getEditingCell());
            assertTrue(page.applyPendingEdits());
            return null;
        });
    }
}
