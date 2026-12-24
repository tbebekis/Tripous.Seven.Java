/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.desktop.fx;

import java.text.DecimalFormatSymbols;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.time.format.FormatStyle;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.TreeMap;

import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.control.PasswordField;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.SplitPane;
import javafx.scene.control.TableView;
import javafx.scene.control.TextInputControl;
import javafx.scene.control.TitledPane;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.Pane;
import javafx.scene.text.Text;
import tripous.data.MemTable;

/** Formats logical FactBox contents independently of JavaFX skins and virtualized cells. */
final class FactBoxText {
    //  ● Values
    /** Reads the text of an eligible logical child. */
    private static String text(Node node) {
        return switch (node) {
            case TextInputControl edt -> edt.getText();
            case Label lbl -> lbl.getText();
            case Text value -> value.getText();
            default -> null;
        };
    }
    /** Writes a rectangular block with two spaces between padded columns. */
    private static void appendRows(StringBuilder result, List<String[]> rows) {
        int[] widths = new int[rows.stream().mapToInt(row -> row.length).max().orElse(0)];
        for (var row : rows) {
            for (int i = 0; i < row.length; i++) {
                widths[i] = Math.max(widths[i], row[i].length());
            }
        }
        for (var row : rows) {
            for (int i = 0; i < row.length; i++) {
                result.append(row[i]);
                if (i + 1 < row.length) {
                    result.append(" ".repeat(widths[i] - row[i].length() + 2));
                }
            }
            result.append(System.lineSeparator());
        }
    }
    /** Orders simple grids by their declared row and column coordinates. */
    private static boolean appendGrid(StringBuilder result, GridPane grid) {
        var rows = new TreeMap<Integer, TreeMap<Integer, String>>();
        for (var cell : grid.getChildren()) {
            if (!cell.isVisible() || cell instanceof PasswordField) {
                continue;
            }
            var value = text(cell);
            if (value == null) {
                return false;
            }
            int row = Objects.requireNonNullElse(GridPane.getRowIndex(cell), 0);
            int column = Objects.requireNonNullElse(GridPane.getColumnIndex(cell), 0);
            rows.computeIfAbsent(row, key -> new TreeMap<>()).put(column, formatValue(value));
        }
        appendRows(result, rows.values().stream().map(row -> row.values().toArray(String[]::new)).toList());
        return true;
    }
    /** Includes every row in view order and uses the managed column's display formatting. */
    private static void appendTable(StringBuilder result, TableView<?> grid) {
        var columns = grid.getVisibleLeafColumns();
        if (columns.isEmpty()) {
            return;
        }
        var rows = new ArrayList<String[]>();
        rows.add(columns.stream().map(column -> formatValue(column.getText())).toArray(String[]::new));
        for (int index = 0; grid.getItems() != null && index < grid.getItems().size(); index++) {
            var row = new String[columns.size()];
            for (int i = 0; i < row.length; i++) {
                var column = columns.get(i);
                var value = column.getCellData(index);
                row[i] = formatValue(column instanceof GridDisplayColumn display ? display.display(value) : value);
            }
            rows.add(row);
        }
        appendRows(result, rows);
    }
    /** Traverses content even in collapsed sections, without visiting skin implementation nodes. */
    private static void appendControl(StringBuilder result, Node node) {
        appendControl(result, node, false);
    }
    /** The JavaFX skin hides the direct content node of a collapsed TitledPane. */
    private static void appendControl(StringBuilder result, Node node, boolean collapsedContent) {
        if (node == null || node instanceof PasswordField || !collapsedContent && !node.isVisible()) {
            return;
        }
        var value = text(node);
        if (value != null) {
            if (!value.isEmpty()) {
                result.append(value).append(System.lineSeparator());
            }
        } else if (node instanceof TableView<?> grid) {
            appendTable(result, grid);
        } else if (node instanceof TitledPane section) {
            result.append(System.lineSeparator());
            if (section.getText() != null && !section.getText().isEmpty()) {
                result.append(section.getText()).append(System.lineSeparator());
            }
            appendControl(result, section.getGraphic());
            appendControl(result, section.getContent(), !section.isExpanded());
        } else if (node instanceof ScrollPane scroll) {
            appendControl(result, scroll.getContent());
        } else if (node instanceof SplitPane split) {
            split.getItems().forEach(child -> appendControl(result, child));
        } else if (node instanceof Pane panel) {
            if (!(panel instanceof GridPane grid) || !appendGrid(result, grid)) {
                panel.getChildren().forEach(child -> appendControl(result, child));
            }
        }
    }

    //  ● Construction
    /** Prevents construction of this formatting utility. */
    private FactBoxText() {
    }

    //  ● Formatting
    /** Localizes common scalar values and keeps each table cell on a single line. */
    static String formatValue(Object value) {
        String result = switch (value) {
            case null -> "";
            case byte[] ignored -> "";
            case Boolean flag -> flag ? "True" : "False";
            case LocalDate date -> DateTimeFormatter.ofLocalizedDate(FormatStyle.SHORT).format(date);
            case LocalTime time -> DateTimeFormatter.ofLocalizedTime(FormatStyle.MEDIUM).format(time);
            case LocalDateTime date -> DateTimeFormatter.ofLocalizedDateTime(FormatStyle.SHORT, FormatStyle.MEDIUM).format(date);
            case Number number -> number.toString().replace('.', DecimalFormatSymbols.getInstance().getDecimalSeparator());
            default -> value.toString();
        };
        return result.replace("\r\n", " ").replace('\r', ' ').replace('\n', ' ').replace('\t', ' ');
    }
    /** Formats a control's displayed labels, sections and data grids. */
    static String formatControl(Node control) {
        var result = new StringBuilder();
        appendControl(result, control);
        return result.toString().stripTrailing();
    }
    /** Reads the current filtered and sorted work view without moving its selection. */
    static String formatTable(MemTable tbl) {
        var rows = new ArrayList<String[]>();
        var columns = tbl.columns();
        rows.add(columns.stream().map(col -> formatValue(col.caption())).toArray(String[]::new));
        for (var row : tbl.dataView().rows()) {
            rows.add(columns.stream().map(col -> formatValue(row.get(col))).toArray(String[]::new));
        }
        var result = new StringBuilder();
        appendRows(result, rows);
        return result.toString().stripTrailing();
    }
}
