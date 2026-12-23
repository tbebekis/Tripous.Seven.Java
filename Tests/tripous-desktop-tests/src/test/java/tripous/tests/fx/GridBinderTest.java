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
import java.time.LocalTime;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;

import javafx.geometry.Pos;
import javafx.scene.Scene;
import javafx.scene.control.TableCell;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.stage.Stage;
import org.junit.jupiter.api.Test;
import tripous.ILocalizer;
import tripous.Texts;
import tripous.data.DataColumn;
import tripous.data.DataColumnType;
import tripous.data.DataFieldType;
import tripous.data.DataRow;
import tripous.data.DateTimeDisplayMode;
import tripous.data.FieldFlags;
import tripous.data.MemTable;
import tripous.data.SelectDef;
import tripous.data.TableDef;
import tripous.desktop.fx.GridBinder;
import tripous.desktop.fx.GridColumnDef;
import tripous.desktop.fx.HorizontalAlignment;
import tripous.desktop.fx.ListSortDirection;

import static org.junit.jupiter.api.Assertions.*;

/** Exercises generated read-only grids through their public JavaFX and Tripous APIs. */
class GridBinderTest extends FxTest {
    //  ● Private methods
    /** Retrieves a rendered cell by its column identifier. */
    private static TableCell<?, ?> cell(TableView<DataRow> grid, String id) {
        for (var node : grid.lookupAll(".table-cell")) {
            if (node instanceof TableCell<?, ?> cell && cell.getIndex() == 0
                    && cell.getTableColumn() != null && id.equals(cell.getTableColumn().getId())) {
                return cell;
            }
        }
        throw new AssertionError("Missing cell " + id);
    }
    /** Returns the visible column identifiers in display order. */
    private static List<String> ids(TableView<DataRow> grid) {
        return grid.getVisibleLeafColumns().stream().map(TableColumn::getId).toList();
    }

    //  ● Local presentation
    /** A SELECT overlay affects only its own grid, even when two grids share a view. */
    @Test
    void isolatesColumnMetadata() throws Exception {
        onFx(() -> {
            var tbl = new MemTable("Customers");
            var colKey = new DataColumn<>("CustomerId", Integer.class);
            var colActive = new DataColumn<>("Active", Integer.class, "Enabled");
            tbl.addColumn(colKey);
            tbl.addColumn(colActive);
            tbl.loadRow(1, -7);
            tbl.loadRow(2, null);
            var select = new SelectDef();
            select.displayLabels().put("ACTIVE", "IsActive");
            select.columnTypes().put("active", EnumSet.of(DataColumnType.Boolean));
            var gridFlags = new TableView<DataRow>();
            var gridValues = new TableView<DataRow>();
            try (var flags = GridBinder.bindGrid(gridFlags, tbl.dataView(), select, null);
                 var values = GridBinder.bindGrid(gridValues, tbl.dataView())) {
                assertEquals("Customer", gridFlags.getColumns().getFirst().getText());
                var flag = gridFlags.getColumns().get(1);
                var number = gridValues.getColumns().get(1);
                assertEquals("Is Active", flag.getText());
                assertEquals("Enabled", number.getText());
                assertEquals(true, flag.getCellData(0));
                assertEquals(false, flag.getCellData(1));
                assertEquals(-7, number.getCellData(0));
                assertFalse(flag.isEditable());
                assertEquals("Enabled", colActive.caption());
                assertTrue(colActive.extendedProperties().isEmpty());
                assertEquals(-7, tbl.currentRow().get(colActive));
                gridValues.getSelectionModel().clearAndSelect(1, number);
                assertSame(tbl.currentRow(), gridFlags.getSelectionModel().getSelectedItem());
                assertEquals(1, gridFlags.getSelectionModel().getSelectedIndex());
            }
            return null;
        });
    }
    /** Honors localizer keys, typed sorting, visibility and caller-owned descriptor state. */
    @Test
    void appliesExplicitLayout() throws Exception {
        onFx(() -> {
            var tbl = new MemTable("Sales");
            var colId = new DataColumn<>("Id", Integer.class);
            var colName = new DataColumn<>("Name", String.class);
            var colQty = new DataColumn<>("Qty", Integer.class);
            tbl.addColumn(colId);
            tbl.addColumn(colName);
            tbl.addColumn(colQty);
            tbl.loadRow(1, "B", 2);
            tbl.loadRow(2, "A", 2);
            tbl.loadRow(3, "C", 10);
            var qty = GridColumnDef.from(colQty).setVisibleIndex(1).setSortIndex(0)
                    .setSortDirection(ListSortDirection.Descending);
            qty.setTitleKey("Units");
            var name = GridColumnDef.from(colName).setVisibleIndex(0).setSortIndex(1);
            var id = GridColumnDef.from(colId).setVisibleIndex(-1);
            var grid = new TableView<DataRow>();
            var previous = Texts.current();
            Texts.setCurrent(new ILocalizer() {
                /** Resolves a label without a fallback. */
                @Override
                public String getText(String key) {
                    return getText(key, key);
                }
                /** Translates the configured title. */
                @Override
                public String getText(String key, String fallback) {
                    return "Units".equals(key) ? "Quantity" : fallback;
                }
                /** Uses the same test translation in any language. */
                @Override
                public String getText(String languageId, String key, String fallback) {
                    return getText(key, fallback);
                }
            });
            try (var binder = GridBinder.bindGrid(grid, tbl.dataView(), List.of(qty, name, id))) {
                assertEquals(List.of("Name", "Qty"), ids(grid));
                assertEquals("Quantity", grid.getVisibleLeafColumn(1).getText());
                assertEquals(List.of("Qty", "Name"), grid.getSortOrder().stream().map(TableColumn::getId).toList());
                assertEquals(List.of(3, 2, 1), grid.getItems().stream().map(row -> row.get(colId)).toList());
                assertEquals(3, tbl.currentRow().get(colId));
                assertFalse(qty.isReadOnly());
                assertEquals("Units", qty.titleKey());
                grid.getSortOrder().getFirst().setSortType(TableColumn.SortType.ASCENDING);
                assertEquals(List.of(2, 1, 3), grid.getItems().stream().map(row -> row.get(colId)).toList());
                assertEquals(3, tbl.currentRow().get(colId));
                assertEquals(2, grid.getSelectionModel().getSelectedIndex());
            } finally {
                Texts.setCurrent(previous);
            }
            tbl.loadRow(4, "D", 1);
            assertEquals(4, tbl.dataView().rows().getFirst().get(colId));
            return null;
        });
    }
    /** Projects the full timestamp, date, time and both split parts as typed values. */
    @Test
    void projectsDateParts() throws Exception {
        onFx(() -> {
            var tbl = new MemTable("Events");
            var table = new TableDef();
            for (var mode : DateTimeDisplayMode.values()) {
                tbl.addColumn(new DataColumn<>(mode.name(), LocalDateTime.class));
                table.addField(mode.name(), DataFieldType.DateTime).setDateTimeDisplayMode(mode);
            }
            var date = LocalDateTime.of(2028, 2, 29, 15, 20, 7);
            var later = date.plusDays(1).minusHours(2);
            tbl.loadRow(date, date, date, date);
            tbl.loadRow(later, later, later, later);
            var grid = new TableView<DataRow>();
            try (var binder = GridBinder.bindGrid(grid, tbl.dataView(), null, table)) {
                assertEquals(List.of("Default", "DateOnly", "TimeOnly", "SeparateDateAndTime",
                        "SeparateDateAndTime_Time"), ids(grid));
                assertEquals(date, grid.getColumns().get(0).getCellData(0));
                assertEquals(date.toLocalDate(), grid.getColumns().get(1).getCellData(0));
                assertEquals(date.toLocalTime(), grid.getColumns().get(2).getCellData(0));
                assertEquals(LocalDate.of(2028, 2, 29), grid.getColumns().get(3).getCellData(0));
                var time = grid.getColumns().get(4);
                assertEquals(LocalTime.of(15, 20, 7), time.getCellData(0));
                grid.getSortOrder().add(time);
                assertEquals(later, tbl.dataView().rows().getFirst().get(0));
                assertEquals(date, tbl.currentRow().get(0));
            }
            return null;
        });
    }

    //  ● Integration
    /** Measures real formatted cells and headers, including the Boolean marker and split time. */
    @Test
    void rendersAndFitsCells() throws Exception {
        onFx(() -> {
            var tbl = new MemTable("Sales");
            var colAmount = new DataColumn<>("Amount", BigDecimal.class);
            var colName = new DataColumn<>("Name", String.class);
            tbl.addColumn(colAmount);
            tbl.addColumn(colName);
            tbl.addColumn(new DataColumn<>("Active", Integer.class));
            tbl.addColumn(new DataColumn<>("When", LocalDateTime.class));
            var table = new TableDef();
            table.addInteger("Active").setFlags(FieldFlags.Boolean);
            table.addField("When", DataFieldType.DateTime).setDateTimeDisplayMode(DateTimeDisplayMode.SeparateDateAndTime);
            var amount = GridColumnDef.from(colAmount).setDisplayFormat("N2").setAlignment(HorizontalAlignment.Right);
            var layout = List.of(amount, GridColumnDef.from(colName), GridColumnDef.from(tbl.findColumn("Active")),
                    GridColumnDef.from(tbl.findColumn("When")));
            var grid = new TableView<DataRow>();
            var stage = new Stage();
            try (var binder = GridBinder.bindGrid(grid, tbl.dataView(), null, table, layout, Locale.US, false)) {
                double initial = grid.getColumns().get(1).getPrefWidth();
                tbl.loadRow(new BigDecimal("1234.5"), "A much longer customer name", 2,
                        LocalDateTime.of(2028, 2, 29, 15, 20));
                assertTrue(grid.getColumns().get(1).getPrefWidth() > initial);
                stage.setScene(new Scene(grid, 850, 200));
                stage.show();
                grid.applyCss();
                grid.layout();
                assertEquals("1,234.50", cell(grid, "Amount").getText());
                assertEquals(Pos.CENTER_RIGHT, cell(grid, "Amount").getAlignment());
                assertEquals("x", cell(grid, "Active").getText());
                assertEquals("2028-02-29", cell(grid, "When").getText());
                assertEquals("15:20", cell(grid, "When_Time").getText());
                tbl.currentRow().set(colName, "A".repeat(300));
                binder.bestFitColumns();
                assertEquals(480, grid.getColumns().get(1).getPrefWidth());
            } finally {
                stage.close();
            }
            return null;
        });
    }
    /** Uses SELECT type flags, field formats and source hints without changing the model. */
    @Test
    void formatsSelectAndFieldValues() throws Exception {
        onFx(() -> {
            var tbl = new MemTable("Orders");
            var colDate = new DataColumn<>("OrderDate", LocalDateTime.class);
            var colActive = new DataColumn<>("Active", Integer.class);
            colActive.extendedProperties().put("IsCheckBox", true);
            tbl.addColumn(colDate);
            tbl.addColumn(colActive);
            tbl.addColumn(new DataColumn<>("Count", BigDecimal.class));
            tbl.addColumn(new DataColumn<>("Code", Integer.class));
            tbl.addColumn(new DataColumn<>("Notes", String.class));
            tbl.loadRow(LocalDateTime.of(2028, 2, 29, 15, 20), -2, new BigDecimal("42.00"), 7, "Open");
            var select = new SelectDef().setColumnType("Count", DataColumnType.Integer)
                    .setColumnType("Active", DataColumnType.Text);
            var table = new TableDef();
            table.addInteger("Code").setDisplayFormat("0000").setTitleKey("OrderCode");
            var grid = new TableView<DataRow>();
            var stage = new Stage();
            try (var binder = GridBinder.bindGrid(grid, tbl.dataView(), select, table, List.of(), Locale.US, true)) {
                stage.setScene(new Scene(grid, 850, 200));
                stage.show();
                grid.applyCss();
                grid.layout();
                assertEquals("2028-02-29", cell(grid, "OrderDate").getText());
                assertEquals("-2", cell(grid, "Active").getText());
                assertEquals("42", cell(grid, "Count").getText());
                assertEquals("0007", cell(grid, "Code").getText());
                assertEquals("Order Code", cell(grid, "Code").getTableColumn().getText());
                assertEquals(Pos.CENTER, cell(grid, "Count").getAlignment());
                assertEquals(Pos.CENTER_LEFT, cell(grid, "Notes").getAlignment());
                assertTrue(colActive.isCheckBox());
            } finally {
                stage.close();
            }
            return null;
        });
    }
    /** A changing schema rebuilds the projection and close removes all listeners. */
    @Test
    void followsViewAndReleasesGrid() throws Exception {
        onFx(() -> {
            var tbl = new MemTable("Items");
            var colId = new DataColumn<>("Id", Integer.class);
            tbl.addColumn(colId);
            tbl.loadRow(1);
            tbl.loadRow(2);
            var DS = tbl.dataView();
            DS.last();
            var grid = new TableView<DataRow>();
            var policy = grid.getSortPolicy();
            var table = new TableDef();
            table.addInteger("Id");
            table.addString("Hidden").setFlags(FieldFlags.Hidden);
            var binder = GridBinder.bindGrid(grid, DS, null, table, List.of(), Locale.US, false);
            assertEquals(1, grid.getSelectionModel().getSelectedIndex());
            tbl.addColumn(new DataColumn<>("Hidden", String.class));
            assertEquals(2, grid.getColumns().size());
            assertEquals(List.of("Id"), ids(grid));
            DS.setRowFilter("Id = 1");
            assertEquals(1, grid.getItems().size());
            assertEquals(1, DS.current().get(colId));
            DS.setRowFilter("");
            DS.addPositionChangingListener(args -> false);
            grid.getSelectionModel().clearAndSelect(1, grid.getColumns().getFirst());
            assertSame(DS.current(), grid.getSelectionModel().getSelectedItem());
            binder.close();
            binder.close();
            assertTrue(grid.getItems().isEmpty());
            assertTrue(grid.getColumns().isEmpty());
            assertSame(policy, grid.getSortPolicy());
            tbl.loadRow(3, "C");
            assertTrue(grid.getItems().isEmpty());
            return null;
        });
    }
    /** Retains a user sort on surviving fields when the source schema changes. */
    @Test
    void preservesSortingAcrossSchemaChanges() throws Exception {
        onFx(() -> {
            var tbl = new MemTable("Sales");
            var colId = new DataColumn<>("Id", Integer.class);
            tbl.addColumn(colId);
            tbl.loadRow(1);
            tbl.loadRow(10);
            var grid = new TableView<DataRow>();
            try (var binder = GridBinder.bindGrid(grid, tbl.dataView(), false)) {
                var column = grid.getColumns().getFirst();
                column.setSortType(TableColumn.SortType.DESCENDING);
                grid.getSortOrder().add(column);
                assertEquals(10, grid.getItems().getFirst().get(colId));
                tbl.addColumn(new DataColumn<>("Other", String.class));
                assertSame(grid.getColumns().getFirst(), grid.getSortOrder().getFirst());
                assertEquals(TableColumn.SortType.DESCENDING, grid.getSortOrder().getFirst().getSortType());
                assertEquals(10, grid.getItems().getFirst().get(colId));
                tbl.removeColumn(colId);
                assertTrue(grid.getSortOrder().isEmpty());
                assertEquals(List.of("Other"), ids(grid));
            }
            return null;
        });
    }
    /** Rejects invalid definitions before modifying an existing grid. */
    @Test
    void rejectsInvalidLayouts() throws Exception {
        onFx(() -> {
            var tbl = new MemTable("Items");
            var colId = new DataColumn<>("Id", Integer.class);
            tbl.addColumn(colId);
            var grid = new TableView<DataRow>();
            var original = new TableColumn<DataRow, String>("Original");
            grid.getColumns().add(original);
            var def = GridColumnDef.from(colId);
            assertThrows(IllegalArgumentException.class, () -> GridBinder.bindGrid(grid, tbl.dataView(), List.of(def, def)));
            def.setName("Unknown");
            assertThrows(IllegalArgumentException.class, () -> GridBinder.bindGrid(grid, tbl.dataView(), List.of(def)));
            assertSame(original, grid.getColumns().getFirst());
            return null;
        });
    }
}
