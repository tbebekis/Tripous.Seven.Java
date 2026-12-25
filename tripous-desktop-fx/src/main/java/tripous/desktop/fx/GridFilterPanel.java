/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.desktop.fx;

import java.text.Collator;
import java.time.DateTimeException;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Predicate;

import javafx.collections.FXCollections;
import javafx.collections.transformation.FilteredList;
import javafx.collections.transformation.SortedList;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Label;
import javafx.scene.control.MenuItem;
import javafx.scene.control.TableView;
import javafx.scene.control.TextField;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.VBox;
import javafx.util.Subscription;
import tripous.Strings;
import tripous.Texts;
import tripous.data.DataColumn;
import tripous.data.DataRow;

/** Column filters shared by locator snapshots and live list bindings. */
final class GridFilterPanel implements AutoCloseable {
    private final TableView<DataRow> grid;
    private final FilteredList<DataRow> filtered;
    private final SortedList<DataRow> sorted;
    private final Map<GridDisplayColumn, Predicate<Object>> filters = new LinkedHashMap<>();
    private final Locale locale;
    private final Runnable refresh;
    private final List<Subscription> headers = new ArrayList<>();
    private final Map<GridDisplayColumn, TextField> editors = new LinkedHashMap<>();

    //  ● Filter expressions
    /** Matches ordered literal fragments without treating punctuation as regular expressions. */
    private static boolean matches(String text, String[] parts) {
        if (parts.length == 1) {
            return text.contains(parts[0]);
        }
        int start = 0;
        for (int i = 0; i < parts.length; i++) {
            String part = parts[i];
            if (i == parts.length - 1) {
                return text.length() - part.length() >= start && text.endsWith(part);
            }
            int index = text.indexOf(part, start);
            if (index < 0 || i == 0 && index != 0) {
                return false;
            }
            start = index + part.length();
        }
        return true;
    }
    /** Parses a comparison operand once, preserving integral precision and local date formats. */
    private Object operand(DataColumn<?> col, GridColumnDef def, String text) {
        if (text.isEmpty()) {
            return null;
        }
        if (def.isBool()) {
            return switch (text.toLowerCase(Locale.ROOT)) {
                case "true", "1", "x" -> true;
                case "false", "0" -> false;
                default -> throw new IllegalArgumentException("Invalid Boolean filter.");
            };
        }
        if (def.dataType() == LocalTime.class) {
            return FieldFormats.parseTime(text);
        }
        if (col.type() == String.class) {
            return text;
        }
        if (!GridValueEditor.supports(col.type())) {
            throw new IllegalArgumentException("Unsupported filter type.");
        }
        return new GridValueEditor(col, null, def, locale).parse(text);
    }
    /** Interprets an explicit operator before considering wildcard or contains matching. */
    private Predicate<Object> compile(GridDisplayColumn column, DataColumn<?> col, String text) {
        for (String op : List.of(">=", "<=", "<>", "!=", ">", "<", "=")) {
            if (text.startsWith(op)) {
                Object right;
                try {
                    String value = Strings.trim(text.substring(op.length()));
                    right = column.lookup() == null ? operand(col, column.definition(), value)
                            : value.isEmpty() ? null : value;
                } catch (IllegalArgumentException | DateTimeException | ArithmeticException invalid) {
                    return value -> false;
                }
                var collator = Collator.getInstance(locale);
                return value -> {
                    if (column.lookup() != null && value != null) {
                        value = column.display(value);
                    }
                    int order = value == right ? 0 : value == null ? -1 : right == null ? 1
                            : value instanceof String ? collator.compare(value, right)
                            : column.getComparator().compare(value, right);
                    return switch (op) {
                        case ">=" -> order >= 0;
                        case "<=" -> order <= 0;
                        case ">" -> order > 0;
                        case "<" -> order < 0;
                        case "=" -> order == 0;
                        default -> order != 0;
                    };
                };
            }
        }
        String[] parts = text.toLowerCase(locale).split("[%*]", -1);
        return value -> matches(column.display(value).toLowerCase(locale), parts);
    }
    /** Evaluates all active column predicates against the same source row. */
    private boolean matchesRow(DataRow row) {
        for (var entry : filters.entrySet()) {
            if (!entry.getValue().test(entry.getKey().projectedValue(row))) {
                return false;
            }
        }
        return true;
    }
    /** Preserves the order and identity of rows from the live data view. */
    List<DataRow> visibleRows(List<DataRow> rows) {
        return filters.isEmpty() ? rows : rows.stream().filter(this::matchesRow).toList();
    }
    /** Changes a single predicate and refreshes the projection that owns the grid. */
    private void apply(GridDisplayColumn column, String text) {
        if (text.isEmpty()) {
            filters.remove(column);
        } else {
            filters.put(column, compile(column, column.sourceColumn(), text));
        }
        var edt = editors.get(column);
        edt.setUserData(text);
        edt.setText(text);
        refresh.run();
    }
    /** Keeps the selected locator row only if it survives filtering. */
    private void refreshSnapshot() {
        var selected = grid.getSelectionModel().getSelectedItem();
        filtered.setPredicate(this::matchesRow);
        int index = selected == null ? -1 : sorted.indexOf(selected);
        if (index < 0) {
            grid.getSelectionModel().clearSelection();
            grid.getFocusModel().focus(-1);
        } else {
            grid.getSelectionModel().clearAndSelect(index);
            grid.scrollTo(index);
        }
    }

    //  ● Column headers
    /** Keeps the filter aligned with its header during resizing, scrolling and reordering. */
    private void addColumn(DataColumn<?> col, List<DataRow> rows) {
        var def = GridColumnDef.from(col).setVisibleIndex(grid.getColumns().size());
        String caption = col.caption().isBlank() ? col.name() : col.caption();
        var column = new GridDisplayColumn(col, def, col.name(), Texts.L(caption), locale);
        column.bestFit(rows);
        grid.getColumns().add(column);
        attach(column);
    }
    /** Attaches to an existing column without replacing its editor or sort settings. */
    private void attach(GridDisplayColumn column) {
        String caption = column.getText();
        var graphic = column.getGraphic();
        double minimum = column.getMinWidth();
        column.setMinWidth(Math.max(minimum, 100));
        var edt = new TextField();
        editors.put(column, edt);
        edt.setUserData("");
        edt.getStyleClass().add("grid-column-filter");
        edt.setAccessibleText(column.getText());
        edt.setMinWidth(0);
        var lbl = new Label(column.getText());
        var header = new VBox(2, lbl, edt);
        header.prefWidthProperty().bind(column.widthProperty().subtract(24));
        column.setText(null);
        column.setGraphic(header);
        edt.addEventFilter(KeyEvent.KEY_PRESSED, event -> {
            String text;
            switch (event.getCode()) {
                case ENTER -> text = Strings.trim(edt.getText());
                case DELETE -> text = "";
                case ESCAPE -> text = null;
                default -> { return; }
            }
            event.consume();
            if (text != null) {
                apply(column, text);
            }
            grid.requestFocus();
            edt.setText((String) edt.getUserData());
        });
        edt.focusedProperty().addListener((o, old, focused) -> {
            if (!focused) {
                edt.setText((String) edt.getUserData());
            }
        });
        var visibility = column.visibleProperty().subscribe((old, visible) -> {
            if (!visible && filters.containsKey(column)) {
                apply(column, "");
            }
        });
        if (filtered == null) {
            var clear = new MenuItem(Texts.L("Clear Column Filter"));
            clear.setOnAction(event -> apply(column, ""));
            var all = new MenuItem(Texts.L("Clear All Filters"));
            all.setOnAction(event -> {
                filters.clear();
                for (var field : editors.values()) {
                    field.setUserData("");
                    field.clear();
                }
                refresh.run();
            });
            var menu = new ContextMenu(clear, all);
            menu.setOnShowing(event -> {
                clear.setDisable(!filters.containsKey(column));
                all.setDisable(filters.isEmpty());
            });
            lbl.setContextMenu(menu);
            headers.add(() -> {
                menu.hide();
                lbl.setContextMenu(null);
            });
        }
        headers.add(() -> {
            visibility.unsubscribe();
            header.prefWidthProperty().unbind();
            column.setGraphic(graphic);
            column.setText(caption);
            column.setMinWidth(minimum);
        });
    }

    //  ● Construction
    /** Adds filter editors to the binder's live list columns. */
    GridFilterPanel(TableView<DataRow> grid, List<GridDisplayColumn> columns, Locale locale, Runnable refresh) {
        this.grid = grid;
        this.locale = locale;
        this.refresh = refresh;
        filtered = null;
        sorted = null;
        columns.forEach(this::attach);
    }
    /** Borrows rows from a completed result without changing its view or requesting more data. */
    GridFilterPanel(TableView<DataRow> grid, List<DataColumn<?>> columns, List<DataRow> rows) {
        this.grid = grid;
        locale = Locale.getDefault(Locale.Category.FORMAT);
        refresh = this::refreshSnapshot;
        filtered = new FilteredList<>(FXCollections.observableArrayList(rows));
        sorted = new SortedList<>(filtered);
        sorted.comparatorProperty().bind(grid.comparatorProperty());
        grid.setItems(sorted);
        for (var col : columns) {
            addColumn(col, rows);
        }
        grid.getSelectionModel().selectFirst();
    }

    //  ● Lifetime
    /** Restores bound headers and releases any separately owned locator snapshot. */
    @Override
    public void close() {
        headers.forEach(Subscription::unsubscribe);
        headers.clear();
        editors.clear();
        if (sorted != null) {
            grid.getSortOrder().clear();
            sorted.comparatorProperty().unbind();
            grid.getColumns().clear();
            grid.setItems(FXCollections.observableArrayList());
        }
        filters.clear();
    }
}
