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
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.text.Text;
import tripous.Sys;
import tripous.Texts;
import tripous.data.DataColumn;
import tripous.data.DataRow;
import tripous.data.DataView;
import tripous.data.FieldDef;

/** Projects typed values for sorting and applies formatting only when rendering a cell. */
final class GridDisplayColumn extends TableColumn<DataRow, Object> {
    private final DataColumn<?> sourceColumn;
    private final String caption;
    private final Function<DataRow, Object> project;
    private final Function<Object, String> format;
    private final GridColumnDef definition;
    private final GridLookup lookup;
    private GridBinder referenceBinder;
    private DataColumn<?> flagColumn;
    private boolean restoreEditable;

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

    //  ● Construction
    /** Creates a read-only column with a stable identifier and a grid-local descriptor. */
    GridDisplayColumn(DataColumn<?> col, GridColumnDef def, String id, String header, Locale locale) {
        this(col, def, id, header, locale, null, false);
    }
    /** Projects lookup keys without applying numeric or Boolean formatting to their labels. */
    GridDisplayColumn(DataColumn<?> col, GridColumnDef def, String id, String header, Locale locale,
                      GridLookup lookup, boolean writable) {
        super(header);
        sourceColumn = col;
        caption = header;
        definition = def;
        this.lookup = lookup;
        project = projection(col, lookup == null ? def.dataType() : Object.class);
        format = lookup == null ? formatter(def, locale) : lookup::label;
        setId(id);
        setEditable(false);
        setVisible(def.visibleIndex() >= 0);
        setSortable(col.type() != byte[].class);
        setSortType(def.sortDirection() == ListSortDirection.Descending ? SortType.DESCENDING : SortType.ASCENDING);
        setCellValueFactory(cell -> new ReadOnlyObjectWrapper<>(project.apply(cell.getValue())));
        if (lookup != null) {
            setComparator(lookup.comparator(locale));
        }
        if (lookup != null && writable) {
            setEditable(true);
            definition.setReadOnly(false);
            setCellFactory(column -> {
                var cell = GridLookupCell.forSource(lookup);
                cell.setAlignment(position(def.alignment()));
                return cell;
            });
            setOnEditCommit(event -> lookup.post(event.getRowValue(), event.getNewValue()));
        } else {
            setCellFactory(column -> new DisplayCell(position(def.alignment())));
        }
    }

    //  ● Reference editors
    /** Supplies the detail binding to cells created by the virtualized table. */
    void setReferenceBinder(GridBinder value) {
        referenceBinder = value;
    }
    /** Returns the detail binding when the host supports reference commands. */
    GridBinder referenceBinder() {
        return referenceBinder;
    }
    /** Returns the lookup adapter for this column, if any. */
    GridLookup lookup() {
        return lookup;
    }

    //  ● Editing
    /** Installs a single-field locator editor while keeping sorting on the display value. */
    void enableLocator(GridLocator locator, DataColumn<?> colKey, DataView ds) {
        setCellFactory(column -> {
            var cell = new GridLocatorCell(locator, colKey, ds, this::display);
            cell.setAlignment(position(definition.alignment()));
            return cell;
        });
        setOnEditCommit(null);
        definition.setReadOnly(false);
        setEditable(true);
    }
    /** Installs direct Boolean toggling or a typed text editor for a writable field. */
    void enableEditing(DataColumn<?> col, FieldDef field, Locale locale) {
        if (definition.isBool()) {
            if (col.type() != Boolean.class && !GridValueEditor.integral(col.type())) {
                return;
            }
            flagColumn = col;
        } else {
            if (!GridValueEditor.supports(col.type())) {
                return;
            }
            var editor = new GridValueEditor(col, field, definition, locale);
            setCellFactory(column -> {
                var cell = new GridTextCell<Object>(editor::parse, this::display, editor::format,
                        Texts.L("Enter a valid value for") + " " + caption() + ".");
                cell.setAlignment(position(definition.alignment()));
                return cell;
            });
            setOnEditCommit(event -> {
                var row = event.getRowValue();
                row.set(col.name(), editor.sourceValue(event.getNewValue(), row.get(col)));
            });
        }
        definition.setReadOnly(false);
        setEditable(true);
    }
    /** Restores editing only when the page itself previously locked this column. */
    void setPageReadOnly(boolean value) {
        if (value && isEditable()) {
            restoreEditable = true;
            setEditable(false);
        } else if (!value && restoreEditable) {
            restoreEditable = false;
            setEditable(true);
        }
    }
    /** Reports whether Space and primary clicks toggle this column directly. */
    boolean isToggle() {
        return flagColumn != null;
    }
    /** Writes a Boolean or a correctly typed zero or one and follows the edited row. */
    void toggle(int index) {
        if (isToggle()) {
            GridBooleanColumn.toggle(this, index, row -> {
                boolean selected = !Sys.toBoolean(row.get(flagColumn));
                row.set(flagColumn.name(), FieldFormats.flag(flagColumn.type(), selected));
            });
        }
    }

    //  ● Presentation
    /** Returns the caption even when a filter header supplies the visual label. */
    String caption() {
        return getText() == null ? caption : getText();
    }
    /** Returns the underlying column even for a projected date or time part. */
    DataColumn<?> sourceColumn() {
        return sourceColumn;
    }
    /** Reads the typed display value without allocating an observable for every filter comparison. */
    Object projectedValue(DataRow row) {
        return project.apply(row);
    }
    /** Renders null values as empty cells. */
    String display(Object value) {
        return value == null ? "" : format.apply(value);
    }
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
        var text = new Text(caption());
        double width = text.getLayoutBounds().getWidth() + 38;
        for (int i = 0; i < Math.min(rows.size(), 200) && width < 480; i++) {
            text.setText(display(project.apply(rows.get(i))));
            width = Math.max(width, text.getLayoutBounds().getWidth() + 24);
        }
        setPrefWidth(Math.clamp(Math.ceil(width), 56, 480));
    }

    /** Displays formatted values and handles writable Boolean markers. */
    private final class DisplayCell extends TableCell<DataRow, Object> {
        //  ● Construction
        /** Applies the column alignment once per cell. */
        DisplayCell(Pos alignment) {
            setAlignment(alignment);
            setEditable(false);
            if (isToggle()) {
                addEventHandler(MouseEvent.MOUSE_CLICKED, event -> {
                    if (!isEmpty() && getTableView().getEditingCell() == null
                            && event.getButton() == MouseButton.PRIMARY && event.getClickCount() == 1) {
                        toggle(getIndex());
                    }
                });
            }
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
