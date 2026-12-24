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
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Predicate;

import javafx.collections.FXCollections;
import javafx.collections.transformation.FilteredList;
import javafx.collections.transformation.SortedList;
import javafx.scene.control.Label;
import javafx.scene.control.TableView;
import javafx.scene.control.TextField;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.VBox;
import tripous.Strings;
import tripous.Texts;
import tripous.data.DataColumn;
import tripous.data.DataRow;

/** A read-only TableView projection with independent sorting and one filter per column. */
final class GridFilterPanel implements AutoCloseable {
    private final TableView<DataRow> grid;
    private final FilteredList<DataRow> filtered;
    private final SortedList<DataRow> sorted;
    private final Map<GridDisplayColumn, Predicate<Object>> filters = new LinkedHashMap<>();
    private final Locale locale = Locale.getDefault(Locale.Category.FORMAT);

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
        if (col.type() == LocalTime.class) {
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
                    right = operand(col, column.definition(), Strings.trim(text.substring(op.length())));
                } catch (IllegalArgumentException | DateTimeException | ArithmeticException invalid) {
                    return value -> false;
                }
                var collator = Collator.getInstance(locale);
                return value -> {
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
    /** Keeps the selected row only if it survives filtering, regardless of its new index. */
    private void apply(GridDisplayColumn column, DataColumn<?> col, String text) {
        var selected = grid.getSelectionModel().getSelectedItem();
        if (text.isEmpty()) {
            filters.remove(column);
        } else {
            filters.put(column, compile(column, col, text));
        }
        filtered.setPredicate(row -> {
            for (var entry : filters.entrySet()) {
                if (!entry.getValue().test(entry.getKey().getCellData(row))) {
                    return false;
                }
            }
            return true;
        });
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
        column.setMinWidth(100);
        var edt = new TextField();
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
                apply(column, col, text);
                edt.setUserData(text);
            }
            grid.requestFocus();
            edt.setText((String) edt.getUserData());
        });
        edt.focusedProperty().addListener((o, old, focused) -> {
            if (!focused) {
                edt.setText((String) edt.getUserData());
            }
        });
        grid.getColumns().add(column);
    }

    //  ● Construction
    /** Borrows rows from a completed result without changing its view or requesting more data. */
    GridFilterPanel(TableView<DataRow> grid, List<DataColumn<?>> columns, List<DataRow> rows) {
        this.grid = grid;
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
    /** Releases the snapshot before the result table is closed. */
    @Override
    public void close() {
        grid.getSortOrder().clear();
        sorted.comparatorProperty().unbind();
        grid.getColumns().clear();
        grid.setItems(FXCollections.observableArrayList());
        filters.clear();
    }
}
