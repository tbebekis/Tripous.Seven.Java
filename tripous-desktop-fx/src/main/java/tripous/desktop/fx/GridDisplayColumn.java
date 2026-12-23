/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.desktop.fx;

import java.text.NumberFormat;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.temporal.TemporalAccessor;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.function.Function;

import javafx.beans.property.ReadOnlyObjectWrapper;
import javafx.geometry.Pos;
import javafx.scene.control.TableCell;
import javafx.scene.control.TableColumn;
import javafx.scene.text.Text;
import tripous.Sys;
import tripous.data.DataColumn;
import tripous.data.DataRow;

/** Projects typed values for sorting and applies formatting only when rendering a cell. */
final class GridDisplayColumn extends TableColumn<DataRow, Object> {
    private final Function<DataRow, Object> project;
    private final Function<Object, String> format;
    private final GridColumnDef definition;

    //  ● Private methods
    /** Preserves the stored type unless the view explicitly projects a flag or date part. */
    private static Function<DataRow, Object> projection(DataColumn<?> col, Class<?> type) {
        return row -> {
            Object value = row.containsColumn(col) ? row.get(col) : null;
            if (type == Boolean.class) {
                return Sys.toBoolean(value);
            }
            if (value instanceof LocalDateTime date) {
                if (type == LocalDate.class) {
                    return date.toLocalDate();
                }
                if (type == LocalTime.class) {
                    return date.toLocalTime();
                }
            }
            return value;
        };
    }
    /** Builds one formatter per column, shared by cells and width measurement on the FX thread. */
    private static Function<Object, String> formatter(GridColumnDef def, Locale locale) {
        if (def.isBool()) {
            return value -> Boolean.TRUE.equals(value) ? "x" : "";
        }
        if (def.dataType() == LocalTime.class) {
            return value -> FieldFormats.timeDisplay.format((LocalTime) value);
        }
        if (def.isDateTime()) {
            var date = FieldFormats.date(def.displayFormat(), locale);
            return value -> date.format((TemporalAccessor) value);
        }
        if (def.isNumeric()) {
            NumberFormat number = "C".equals(def.displayFormat()) ? NumberFormat.getCurrencyInstance(locale)
                    : FieldFormats.number(def.displayFormat(), locale);
            if (number != null) {
                return number::format;
            }
        }
        return value -> value instanceof byte[] ? "" : value.toString();
    }
    /** Converts desktop alignment to the matching JavaFX cell position. */
    private static Pos position(HorizontalAlignment alignment) {
        return switch (alignment) {
            case Center -> Pos.CENTER;
            case Right -> Pos.CENTER_RIGHT;
            case Left, Stretch -> Pos.CENTER_LEFT;
        };
    }
    /** Renders null values as empty cells. */
    private String display(Object value) {
        return value == null ? "" : format.apply(value);
    }

    //  ● Construction
    /** Creates a read-only column with a stable identifier and a grid-local descriptor. */
    GridDisplayColumn(DataColumn<?> col, GridColumnDef def, String id, String header, Locale locale) {
        super(header);
        definition = def;
        project = projection(col, def.dataType());
        format = formatter(def, locale);
        setId(id);
        setEditable(false);
        setVisible(def.visibleIndex() >= 0);
        setSortable(col.type() != byte[].class);
        setSortType(def.sortDirection() == ListSortDirection.Descending ? SortType.DESCENDING : SortType.ASCENDING);
        setCellValueFactory(cell -> new ReadOnlyObjectWrapper<>(project.apply(cell.getValue())));
        setCellFactory(column -> new DisplayCell(position(def.alignment())));
    }

    //  ● Presentation
    /** Returns the grid-local metadata for ordering and sorting. */
    GridColumnDef definition() {
        return definition;
    }
    /** Captures the sort direction and typed projection without retaining the grid in the data view. */
    Comparator<DataRow> order() {
        Comparator<DataRow> order = Comparator.comparing(project, getComparator());
        return getSortType() == SortType.DESCENDING ? order.reversed() : order;
    }
    /** Measures the header and a bounded sample of displayed data without requiring a skin. */
    void bestFit(List<DataRow> rows) {
        var text = new Text(getText());
        double width = text.getLayoutBounds().getWidth() + 38;
        for (int i = 0; i < Math.min(rows.size(), 200) && width < 480; i++) {
            text.setText(display(project.apply(rows.get(i))));
            width = Math.max(width, text.getLayoutBounds().getWidth() + 24);
        }
        setPrefWidth(Math.clamp(Math.ceil(width), 56, 480));
    }

    /** Displays formatted, non-interactive values in virtualized table cells. */
    private final class DisplayCell extends TableCell<DataRow, Object> {
        //  ● Construction
        /** Applies the column alignment once per cell. */
        DisplayCell(Pos alignment) {
            setAlignment(alignment);
            setEditable(false);
        }

        //  ● Presentation
        /** Clears recycled cells before they display another row. */
        @Override
        protected void updateItem(Object value, boolean empty) {
            super.updateItem(value, empty);
            setText(empty ? null : display(value));
        }
    }
}
