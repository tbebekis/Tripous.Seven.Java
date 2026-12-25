/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.desktop.fx;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.BiConsumer;

import javafx.scene.control.Control;
import javafx.scene.control.TableCell;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import tripous.Strings;
import tripous.Sys;
import tripous.Texts;
import tripous.data.DataColumn;
import tripous.data.DataColumnType;
import tripous.data.DataRow;
import tripous.data.DataView;
import tripous.data.DateTimeDisplayMode;
import tripous.data.FieldDef;
import tripous.data.LookupSource;
import tripous.data.MemTable;
import tripous.data.SelectDef;
import tripous.data.TableDef;

/** Owns the generated columns and data-view connection of one JavaFX table. */
public final class GridBinder extends Binding {
    /** Associates a projected work column with its optional locator editor. */
    record ProjectedField(String name, GridLocator locator) {
    }

    /** Keeps the definition and data providers for schema rebuilds. */
    private record Projection(List<ProjectedField> fields, IRegistryItemFinder finder, IDetailReferenceSource references) {
    }

    private final TableView<DataRow> grid;
    private final DataView DS;
    private final SelectDef select;
    private final TableDef table;
    private final List<GridColumnDef> definitions;
    private final Projection projection;
    private final Map<String, LookupSource> sources = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
    private final Locale locale;
    private final GridBinding binding;
    private GridFilterPanel filterPanel;
    private ReferenceContextMenuHost menuHost;
    private final List<DataRow> boundItems;
    private final boolean editable;
    private final boolean initiallyEditable;
    private List<DataColumn<?>> schema;
    private List<GridDisplayColumn> columns;
    private boolean pageReadOnly;
    private boolean inserting = true;
    private boolean restoreEditable;
    private Boolean idColumnsVisible;
    private boolean fitted;
    private boolean closed;

    //  ● Private methods
    /** Prevents a detached binder from controlling a subsequently rebound grid. */
    private void checkOpen() {
        if (closed) {
            throw new IllegalStateException("GridBinder is closed.");
        }
    }
    /** Localizes a caption and removes a trailing Id word from compound names. */
    private static String header(String key) {
        var words = Strings.splitToWordList(Texts.L(key)).stream().map(String::strip)
                .filter(word -> !word.isEmpty()).toList();
        if (words.size() > 1 && words.getLast().equalsIgnoreCase("Id")) {
            words = words.subList(0, words.size() - 1);
        }
        return String.join(" ", words);
    }
    /** Resolves presentation flags without writing them back to the source column. */
    private Set<DataColumnType> types(DataColumn<?> col) {
        if (select != null && select.columnTypes().containsKey(col.name())) {
            return select.columnTypes().get(col.name());
        }
        Object value = col.extendedProperties().get("ColumnType");
        if (value instanceof DataColumnType type) {
            return EnumSet.of(type);
        }
        if (value instanceof Integer mask) {
            return DataColumnType.fromMask(mask);
        }
        var result = DataColumnType.none();
        if (value instanceof Set<?> flags) {
            for (var flag : flags) {
                if (flag instanceof DataColumnType type) {
                    result.add(type);
                }
            }
        }
        return result;
    }
    /** Resolves an explicit grid title, SELECT label, field title or source caption in that order. */
    private String title(DataColumn<?> col, FieldDef field, GridColumnDef explicit) {
        if (explicit != null && !explicit.isTitleKeyEmpty()) {
            return explicit.titleKey();
        }
        String label = select == null ? null : select.displayLabels().get(col.name());
        if (label != null && !label.isBlank()) {
            return label;
        }
        if (field != null && !field.isTitleKeyEmpty()) {
            return field.titleKey();
        }
        return col.caption().isBlank() ? col.name() : col.caption();
    }
    /** Keeps restricted fields and fields requiring specialized editors out of direct cell editing. */
    private boolean allowsEditing(DataColumn<?> col, FieldDef field, GridColumnDef def, Set<DataColumnType> types) {
        if (!editable || col.readOnly() || col.isComputed() || def.isReadOnly()
                || (types.contains(DataColumnType.Lookup) && !def.hasLookup()) || types.contains(DataColumnType.Image)
                || types.contains(DataColumnType.Memo)) {
            return false;
        }
        if (table != null && table.isDetail() && col.name().equalsIgnoreCase(table.detailField())) {
            return false;
        }
        return field == null || !field.isReadOnly() && !field.isReadOnlyUI()
                && !field.isLocator() && !field.isMemo() && !field.isLargeMemo() && !field.isImage()
                && !field.isImagePath() && (field.snapshotOf() == null || field.snapshotOf().isBlank())
                && (field.tableDef() == null || !field.tableDef().isJoin());
    }
    /** Remote choices belong to a field. Local columns share sources by lookup name. */
    private LookupSource lookupSource(FieldDef field, String name) {
        if (projection != null && projection.references() != null) {
            return Objects.requireNonNull(projection.references().getLookup(field), "Missing field lookup: " + name);
        }
        return sources.computeIfAbsent(name, key -> {
            var finder = projection == null ? StaticRegistryItemFinder.INSTANCE : projection.finder();
            var definition = finder.findLookup(key);
            if (definition == null) {
                throw new NoSuchElementException("Descriptor not found: " + key);
            }
            return definition.create();
        });
    }
    /** Combines metadata on a private copy and projects split date-time fields into two columns. */
    private void addColumns(List<GridDisplayColumn> result, DataColumn<?> col, GridColumnDef explicit) {
        FieldDef field = table == null ? null : table.findColumnField(col.name());
        var def = explicit == null ? GridColumnDef.from(col, field) : explicit.clone();
        def.setName(col.name());
        if (editable && !def.hasLookup() && field != null && field.isLookup()) {
            def.setLookupSource(field.lookupSource());
        }
        var flags = types(col);
        boolean writable = allowsEditing(col, field, def, flags);
        def.setDataType(col.type()).setSourceAllowsNull(col.allowDbNull()).setReadOnly(true);
        def.setTitleKey(title(col, field, explicit));
        if (field != null && !def.hasEditFormat()) {
            def.setEditFormat(field.editFormat());
        }
        if (field != null && !def.hasDisplayFormat()) {
            def.setDisplayFormat(field.displayFormat());
        }
        if (explicit == null && field != null && field.isHidden()) {
            def.setVisibleIndex(-1);
        }
        if (editable && def.hasLookup()) {
            var source = lookupSource(field, def.lookupSource());
            var lookup = new GridLookup(col, field, source);
            result.add(new GridDisplayColumn(col, def, col.name(), header(def.titleKey()), locale, lookup, writable));
            return;
        }
        var mode = field == null ? DateTimeDisplayMode.Default : field.dateTimeDisplayMode();
        boolean text = flags.contains(DataColumnType.Text) || flags.contains(DataColumnType.Memo);
        if (text && !flags.contains(DataColumnType.Boolean)) {
            def.setDataType(String.class);
        }
        boolean flag = flags.contains(DataColumnType.Boolean)
                || !text && (def.isBool() || col.isCheckBox() || field != null && field.isBoolean());
        if (explicit == null) {
            def.setAlignment(flag || def.isDateTime() || def.isNumeric()
                    ? HorizontalAlignment.Center : HorizontalAlignment.Left);
        }
        String id = col.name();
        String caption = header(def.titleKey());
        if (flag) {
            def.setDataType(Boolean.class);
        } else if (def.dataType() == LocalDateTime.class && mode == DateTimeDisplayMode.SeparateDateAndTime) {
            var date = def.clone().setDataType(LocalDate.class).setDisplayFormat(Sys.settings().dateFormat());
            var time = def.setDataType(LocalTime.class).setDisplayFormat("HH:mm");
            date.setTitleKey("Date");
            time.setTitleKey("Time");
            date.setEditFormat(Sys.settings().dateFormat());
            time.setEditFormat("HH:mm");
            var dateColumn = new GridDisplayColumn(col, date, id, Texts.L("Date"), locale);
            var timeColumn = new GridDisplayColumn(col, time, id + "_Time", Texts.L("Time"), locale);
            if (writable) {
                dateColumn.enableEditing(col, field, locale);
                timeColumn.enableEditing(col, field, locale);
            }
            result.add(dateColumn);
            result.add(timeColumn);
            return;
        } else if (def.dataType() == LocalDateTime.class && mode == DateTimeDisplayMode.TimeOnly) {
            def.setDataType(LocalTime.class).setDisplayFormat("HH:mm");
        } else if (def.isDateTime() && (mode == DateTimeDisplayMode.DateOnly || flags.contains(DataColumnType.Date))) {
            def.setDataType(LocalDate.class).setDisplayFormat(Sys.settings().dateFormat());
            if (col.type() == LocalDateTime.class) {
                def.setEditFormat(Sys.settings().dateFormat());
            }
        } else if (!def.hasDisplayFormat()) {
            if (def.isNumeric() && flags.contains(DataColumnType.Integer)) {
                def.setDisplayFormat("0");
            } else if (def.isNumeric() && flags.contains(DataColumnType.Currency)) {
                def.setDisplayFormat("C");
            } else if (def.isNumeric() && flags.contains(DataColumnType.Decimal)) {
                def.setDisplayFormat(Sys.settings().numericFormat());
            } else if (def.dataType() == LocalDateTime.class && !flags.contains(DataColumnType.DateTime)
                    && id.toLowerCase(Locale.ROOT).endsWith("date")) {
                def.setDisplayFormat(Sys.settings().dateFormat());
            }
        }
        var column = new GridDisplayColumn(col, def, id, caption, locale);
        if (writable) {
            column.enableEditing(col, field, locale);
        }
        result.add(column);
    }
    /** Displays a mapped value while applying edit restrictions to the reference key. */
    private void addLocatorColumn(List<GridDisplayColumn> result, String name, GridLocator locator) {
        var col = DS.table().findColumn(name);
        var colKey = DS.table().findColumn(locator.reference().name());
        if (col == null || colKey == null) {
            return;
        }
        var def = GridColumnDef.from(col, locator.target());
        def.setName(colKey.name());
        def.setReadOnly(true);
        var column = new GridDisplayColumn(col, def, col.name(), locator.target().title(), locale);
        if (editable && !colKey.readOnly() && !colKey.isComputed()
                && !locator.reference().isReadOnly() && !locator.reference().isReadOnlyUI()) {
            column.enableLocator(locator, colKey, DS);
        }
        result.add(column);
    }
    /** Resolves a declared field, allowing a deferred schema or a later column removal. */
    private void addNamedColumns(List<GridDisplayColumn> result, String name, GridColumnDef explicit) {
        var col = DS.table().findColumn(name);
        if (col != null) {
            addColumns(result, col, explicit);
        } else if (schema == null && !DS.table().columns().isEmpty()) {
            throw new IllegalArgumentException("Unknown grid field: " + name);
        }
    }
    /** Builds a stable projection in schema order or the supplied visible order. */
    private List<GridDisplayColumn> createColumns() {
        var result = new ArrayList<GridDisplayColumn>();
        if (projection != null) {
            for (var field : projection.fields()) {
                if (field.locator() == null) {
                    addNamedColumns(result, field.name(), null);
                } else {
                    addLocatorColumn(result, field.name(), field.locator());
                }
            }
        } else if (definitions.isEmpty()) {
            for (var col : DS.table().columns()) {
                addColumns(result, col, null);
            }
        } else {
            for (var def : definitions) {
                addNamedColumns(result, def.fieldName(), def);
            }
        }
        result.sort(Comparator.comparingInt(column -> column.isVisible()
                ? column.definition().visibleIndex() : Integer.MAX_VALUE));
        var ids = new TreeSet<String>(String.CASE_INSENSITIVE_ORDER);
        for (var column : result) {
            if (!ids.add(column.getId())) {
                throw new IllegalArgumentException("Duplicate grid column: " + column.getId());
            }
        }
        return result;
    }
    /** Applies page restrictions to both date parts using the original field name. */
    private void updatePageColumns() {
        for (var column : columns) {
            String name = column.definition().fieldName();
            var field = table == null ? null : table.findColumnField(name);
            boolean locked = pageReadOnly || (!inserting && field != null && field.isReadOnlyEdit());
            if (locked && grid.getEditingCell() != null && grid.getEditingCell().getTableColumn() == column) {
                cancelPendingEdits();
            }
            column.setPageReadOnly(locked);
            if (idColumnsVisible != null && Strings.endsWithText(name, "Id")
                    && !column.definition().hasLookup() && (field == null || !field.isLocator())) {
                column.setVisible(idColumnsVisible);
            }
        }
    }
    /** Installs generated columns and their initial multi-column sort under the binding's event guard. */
    private void installColumns() {
        var order = new ArrayList<GridDisplayColumn>();
        boolean preserveSort = schema != null && !grid.getSortOrder().isEmpty();
        if (preserveSort) {
            for (var previous : grid.getSortOrder()) {
                for (var column : columns) {
                    if (column.isSortable() && column.getId().equalsIgnoreCase(previous.getId())) {
                        column.setSortType(previous.getSortType());
                        order.add(column);
                        break;
                    }
                }
            }
        } else {
            columns.stream().filter(column -> column.isSortable() && column.definition().sortIndex() >= 0)
                    .sorted(Comparator.comparingInt(column -> column.definition().sortIndex())).forEach(order::add);
        }
        grid.getSortOrder().clear();
        if (pageReadOnly || !inserting || idColumnsVisible != null) {
            updatePageColumns();
        }
        setMenuHost(menuHost);
        if (filterPanel != null) {
            filterPanel.close();
            filterPanel = new GridFilterPanel(grid, columns, locale, binding::refresh);
        }
        grid.getColumns().setAll(columns);
        grid.getSortOrder().setAll(order);
        if ((!order.isEmpty() || preserveSort) && !sort()) {
            grid.getSortOrder().clear();
        }
        fitted = false;
    }

    //  ● Construction
    /** Checks all column definitions before taking over the grid. */
    private GridBinder(TableView<DataRow> grid, DataView ds, SelectDef select, TableDef table,
                       List<GridColumnDef> definitions, Locale locale, boolean goToFirst, boolean editable,
                       Map<String, LookupSource> sources, Projection projection) {
        this.projection = projection;
        this.grid = Objects.requireNonNull(grid, "grid");
        DS = Objects.requireNonNull(ds, "data source");
        this.select = select;
        this.table = table;
        this.definitions = List.copyOf(definitions);
        this.locale = Objects.requireNonNull(locale, "locale");
        this.editable = editable;
        this.sources.putAll(sources);
        initiallyEditable = grid.isEditable();
        columns = createColumns();
        if (editable) {
            grid.setEditable(true);
        }
        binding = new GridBinding(grid, ds, this);
        boundItems = grid.getItems();
        if (goToFirst && DS.count() > 0) {
            DS.first();
        }
    }

    //  ● Binding
    /** Generates columns from the schema and selects the first visible row. */
    public static GridBinder bindGrid(TableView<DataRow> grid, DataView ds) {
        return bindGrid(grid, ds, null, null);
    }
    /** Generates columns from the schema and optionally moves to the first row. */
    public static GridBinder bindGrid(TableView<DataRow> grid, DataView ds, boolean goToFirst) {
        return bindGrid(grid, ds, null, null, List.of(), Locale.getDefault(Locale.Category.FORMAT), goToFirst);
    }
    /** Uses optional SELECT and table metadata for the complete schema. */
    public static GridBinder bindGrid(TableView<DataRow> grid, DataView ds, SelectDef select, TableDef table) {
        return bindGrid(grid, ds, select, table, List.of(), Locale.getDefault(Locale.Category.FORMAT), true);
    }
    /** Displays an explicit projection. An empty list selects the complete schema. */
    public static GridBinder bindGrid(TableView<DataRow> grid, DataView ds, List<GridColumnDef> definitions) {
        return bindGrid(grid, ds, null, null, definitions, Locale.getDefault(Locale.Category.FORMAT), true);
    }
    /** Binds a grid-local layout, optionally preserving the data view's current row. */
    public static GridBinder bindGrid(TableView<DataRow> grid, DataView ds, SelectDef select, TableDef table,
                                      List<GridColumnDef> definitions, Locale locale, boolean goToFirst) {
        return new GridBinder(grid, ds, select, table, definitions, locale, goToFirst, false, Map.of(), null);
    }

    //  ● Editable grids
    /** Creates editors for supported writable schema columns. */
    public static GridBinder bindEditableGrid(TableView<DataRow> grid, DataView ds) {
        return bindEditableGrid(grid, ds, null, null);
    }
    /** Creates schema editors and optionally selects the first visible row. */
    public static GridBinder bindEditableGrid(TableView<DataRow> grid, DataView ds, boolean goToFirst) {
        return bindEditableGrid(grid, ds, null, null, List.of(), Locale.getDefault(Locale.Category.FORMAT), goToFirst);
    }
    /** Applies field restrictions and formats to the generated editors. */
    public static GridBinder bindEditableGrid(TableView<DataRow> grid, DataView ds, TableDef table) {
        return bindEditableGrid(grid, ds, null, table);
    }
    /** Combines SELECT presentation hints and field definitions on an editable grid. */
    public static GridBinder bindEditableGrid(TableView<DataRow> grid, DataView ds, SelectDef select, TableDef table) {
        return bindEditableGrid(grid, ds, select, table, List.of(), Locale.getDefault(Locale.Category.FORMAT), true);
    }
    /** Creates editors for the selected grid columns. */
    public static GridBinder bindEditableGrid(TableView<DataRow> grid, DataView ds, List<GridColumnDef> definitions) {
        return bindEditableGrid(grid, ds, null, null, definitions, Locale.getDefault(Locale.Category.FORMAT), true);
    }
    /** Configures the layout, application locale and initial selection of an editable grid. */
    public static GridBinder bindEditableGrid(TableView<DataRow> grid, DataView ds, SelectDef select, TableDef table,
                                              List<GridColumnDef> definitions, Locale locale, boolean goToFirst) {
        return bindEditableGrid(grid, ds, select, table, definitions, locale, goToFirst, Map.of());
    }
    /** Uses form-owned lookup sources by name before resolving other names through the registry. */
    public static GridBinder bindEditableGrid(TableView<DataRow> grid, DataView ds, SelectDef select, TableDef table,
                                              List<GridColumnDef> definitions, Locale locale, boolean goToFirst,
                                              Map<String, LookupSource> sources) {
        return new GridBinder(grid, ds, select, table, definitions, locale, goToFirst, true, sources, null);
    }
    /** Uses only the requested fields, even when none qualify. Preserves an existing selection. */
    static GridBinder bindProjectedGrid(TableView<DataRow> grid, UiDetailTableInfo info, List<ProjectedField> fields) {
        var ds = info.table().dataView();
        var projection = new Projection(List.copyOf(fields), info.registryFinder(), info.detailReferences());
        return new GridBinder(grid, ds, null, info.tableDef(), List.of(), Locale.getDefault(Locale.Category.FORMAT),
                ds.current() == null, true, Map.of(), projection);
    }

    //  ● List filters
    /** Reports whether the optional per-column list filter editors are installed. */
    public boolean isFilterPanelVisible() {
        return filterPanel != null;
    }
    /** Enables local filters for a list grid. Detail grids cannot install this panel. */
    public void setFilterPanelVisible(boolean value) {
        checkOpen();
        if (value == isFilterPanelVisible()) {
            return;
        }
        if (value && (projection != null || table != null && table.isDetail()
                || DS.table() instanceof MemTable tbl && tbl.isDetail())) {
            throw new IllegalStateException("Column filters are available only on list grids.");
        }
        if (!applyPendingEdits()) {
            return;
        }
        if (value) {
            filterPanel = new GridFilterPanel(grid, columns, locale, binding::refresh);
        } else {
            filterPanel.close();
            filterPanel = null;
            binding.refresh();
        }
    }
    /** Filters the current view locally without changing its row filter or sort order. */
    List<DataRow> visibleRows() {
        return filterPanel == null ? DS.rows() : filterPanel.visibleRows(DS.rows());
    }

    //  ● Synchronization
    /** Checks that the original view and its JavaFX projection are still attached. */
    boolean isBoundTo(TableView<DataRow> target, DataView view) {
        return !closed && grid == target && DS == view && grid.getItems() == boundItems;
    }
    /** Applies the page mode while preserving a grid that was already locked. */
    void setPageReadOnly(boolean value, boolean insertMode) {
        checkOpen();
        pageReadOnly = value;
        inserting = insertMode;
        if (value && grid.isEditable()) {
            cancelPendingEdits();
            restoreEditable = true;
            grid.setEditable(false);
        } else if (!value && restoreEditable) {
            restoreEditable = false;
            grid.setEditable(true);
        }
        updatePageColumns();
    }
    /** Changes plain identifier visibility and keeps the policy on schema replacement. */
    void applyIdColumnsVisible(boolean value) {
        checkOpen();
        idColumnsVisible = value;
        updatePageColumns();
    }
    /** Rebuilds the projection only when the schema changes. */
    void refreshColumns() {
        var current = DS.table().columns();
        if (!current.equals(schema)) {
            if (schema != null) {
                columns = createColumns();
            }
            installColumns();
            schema = current;
        }
        if (!fitted) {
            bestFitColumns();
        }
    }
    /** Sorts the shared view by typed values, independently of cell text and grid lifetime. */
    boolean sort() {
        Comparator<DataRow> order = null;
        for (TableColumn<DataRow, ?> column : grid.getSortOrder()) {
            if (column instanceof GridDisplayColumn display) {
                var next = display.order();
                order = order == null ? next : order.thenComparing(next);
            }
        }
        return DS.sort(order);
    }
    /** Recalculates widths from headers and the first 200 visible rows. */
    public void bestFitColumns() {
        if (!closed) {
            var rows = DS.rows();
            for (var column : columns) {
                column.bestFit(rows);
            }
            fitted = !rows.isEmpty();
        }
    }

    //  ● Reference menus
    /** Enables menus only on detail grids with a host. */
    void setMenuHost(ReferenceContextMenuHost host) {
        menuHost = host;
        columns.forEach(column -> column.setReferenceBinder(host == null ? null : this));
    }
    /** Connects a menu to the active editor and the underlying key column. */
    ReferenceContextMenu attachMenu(TableCell<DataRow, ?> cell, Control caller, GridLocator locator,
                                    BiConsumer<ReferenceMenuCommandContext, ReferenceContextMenu.Selection> assign) {
        var column = (GridDisplayColumn) cell.getTableColumn();
        var field = table.findColumnField(column.definition().fieldName());
        var col = DS.table().findColumn(field.name());
        var source = locator == null ? column.lookup().source() : null;
        var row = cell.getTableRow().getItem();
        var menu = menuHost.createReferenceContextMenu();
        menu.attach(menuHost, new ReferenceContextMenu.Target(this, caller, field, col, DS,
                locator == null ? null : locator.definition(), locator == null ? column.lookup()::source : null,
                () -> isBoundTo(cell.getTableView(), DS) && grid.isEditable() && !grid.isDisabled()
                        && cell.isEditing() && cell.isEditable() && !cell.isDisabled() && column.isEditable() && column.isVisible()
                        && column.getTableView() == grid && cell.getTableRow() != null
                        && cell.getTableRow().getItem() == row
                        && grid.getSelectionModel().getSelectedItem() == row && DS.current() == row,
                assign, (replacement, keepEditor) -> refreshLookup(column, source, replacement, keepEditor)));
        return menu;
    }
    /** Updates only the requested remote field, or all local columns sharing the source. */
    private void refreshLookup(GridDisplayColumn origin, LookupSource source, LookupSource replacement, boolean keepEditor) {
        boolean remote = projection != null && projection.references() != null;
        if (!keepEditor) {
            cancelPendingEdits();
        }
        for (var column : columns) {
            var lookup = column.lookup();
            if (lookup != null && (remote ? column == origin : lookup.source() == source)) {
                lookup.refresh(replacement);
                column.setComparator(lookup.comparator(locale));
            }
        }
        if (!keepEditor) {
            grid.refresh();
        }
    }

    //  ● Pending edits
    /** Posts the active cell before Save. Invalid input stays in the editor and returns false. */
    public boolean applyPendingEdits() {
        checkOpen();
        return !editable || binding.postActiveEditor();
    }
    /** Applies the active draft through the common binding API. */
    @Override
    public void applyPendingEdit() {
        applyPendingEdits();
    }
    /** Discards only the active cell draft, preserving previously posted row changes. */
    public void cancelPendingEdits() {
        checkOpen();
        if (editable && grid.getEditingCell() != null) {
            grid.edit(-1, null);
        }
    }

    //  ● Lifecycle
    /** Detaches listeners and removes the managed columns and rows, leaving the view open. */
    @Override
    public void close() {
        if (!closed) {
            cancelPendingEdits();
            closed = true;
            if (editable) {
                grid.setEditable(initiallyEditable);
            }
            setMenuHost(null);
            if (filterPanel != null) {
                filterPanel.close();
                filterPanel = null;
            }
            binding.close();
            grid.getSortOrder().clear();
            grid.getColumns().clear();
            grid.getItems().clear();
            columns = List.of();
        }
    }
}
