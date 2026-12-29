/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.desktop.fx;

import java.sql.SQLException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import javafx.beans.binding.Bindings;
import javafx.geometry.Insets;
import javafx.geometry.Orientation;
import javafx.geometry.VPos;
import javafx.scene.Node;
import javafx.scene.control.CheckBox;
import javafx.scene.control.Tab;
import javafx.scene.control.TitledPane;
import javafx.scene.layout.ColumnConstraints;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.Pane;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import tripous.Strings;
import tripous.Texts;
import tripous.data.FieldDef;
import tripous.data.TableDef;

/** Builds the field groups and top-level layout of an item page. */
public final class UiItemPage {
    private static final double gap = 16;
    private static final double inset = 6;

    /** Stacks rows independently in each column without reparenting focused editors. */
    private static final class FieldColumns extends Pane {
        private final int requested;

        //  ● Layout
        /** Measures and places the same rows, restarting the vertical offset for each column. */
        private double arrange(double width, boolean place) {
            int columns = getFittedColumnCount(width, requested);
            int run = rowsPerColumn(getChildren().size(), columns);
            double available = width - snappedLeftInset() - snappedRightInset() - gap * (columns - 1);
            double columnWidth = Math.max(0, available / columns);
            double y = 0;
            double height = 0;
            int index = 0;
            for (var row : getChildren()) {
                y = index % run == 0 ? snappedTopInset() : y + 6;
                double h = snapSizeY(row.prefHeight(width > 0 ? columnWidth : -1));
                if (place) {
                    double x = snappedLeftInset() + (index / run) * (columnWidth + gap);
                    row.resizeRelocate(snapPositionX(x), y, snapPositionX(x + columnWidth) - snapPositionX(x), h);
                }
                y += h;
                height = Math.max(height, y);
                index++;
            }
            return height + snappedBottomInset();
        }

        //  ● Construction
        /** Retains the form's column limit across viewport changes. */
        FieldColumns(int requested) {
            this.requested = requested;
            setMinWidth(0);
            setPadding(new Insets(12, inset, 6, inset));
        }

        //  ● Sizing
        /** The available width determines the number of columns. */
        @Override
        public Orientation getContentBias() {
            return Orientation.HORIZONTAL;
        }
        /** Measures the tallest column at the requested width. */
        @Override
        protected double computePrefHeight(double width) {
            return arrange(width < 0 ? getWidth() : width, false);
        }
        /** Keeps all rows reachable through the surrounding scroll pane. */
        @Override
        protected double computeMinHeight(double width) {
            return computePrefHeight(width);
        }
        /** Keeps the preferred width independent of the current row positions. */
        @Override
        protected double computePrefWidth(double height) {
            return requested * Ui.settings().formColumnWidth() + gap * (requested - 1) + 2 * inset;
        }
        /** Places rows in declaration order. */
        @Override
        protected void layoutChildren() {
            arrange(getWidth(), true);
        }
    }

    //  ● Layout helpers
    /** Calculates the vertical run before the next visual column begins. */
    private static int rowsPerColumn(int count, int columns) {
        return Math.max(1, Math.ceilDiv(count, columns));
    }
    /** Allows the allocated width to shrink below the preferred size of a control. */
    private static ColumnConstraints percentage(double percent) {
        var column = new ColumnConstraints();
        column.setMinWidth(0);
        column.setPercentWidth(percent);
        return column;
    }
    /** Creates a single field row with separate caption, editor and trailing space. */
    private static GridPane createRow(UiItemContext context, UiTableInfo info, ItemBinder binder, FieldDef field)
            throws SQLException {
        var row = new GridPane();
        row.setMinWidth(0);
        row.getColumnConstraints().addAll(percentage(28), percentage(70), percentage(2));
        Node editor;
        if (isBooleanField(field)) {
            var ch = new CheckBox(field.title());
            binder.bind(ch, UiFactory.getColumn(field, binder), field);
            editor = ch;
            row.add(ch, 1, 0);
        } else if (field.isImage()) {
            editor = UiFactory.createImageControl(field, binder);
            row.add(editor, 0, 0, 2, 1);
        } else {
            var lbl = UiFactory.createFieldLabel(field);
            editor = context.createEditorFunc().create(field, binder);
            lbl.setLabelFor(editor);
            lbl.setMinWidth(0);
            GridPane.setMargin(lbl, new Insets(0, 6, 0, 0));
            GridPane.setValignment(editor, VPos.CENTER);
            GridPane.setFillHeight(editor, false);
            row.add(lbl, 0, 0);
            row.add(editor, 1, 0);
        }
        if (editor instanceof Region region) {
            region.setMinWidth(0);
        }
        UiItemInfo.addFieldUiInfo(info, field, editor);
        return row;
    }
    /** Builds master and direct one-to-one groups together so a failed opening can be retried. */
    private static void createTopGroups(UiItemContext context, VBox panel) throws SQLException {
        var root = context.topTableUiInfo();
        var binder = context.itemBinder();
        int bindingCount = binder.bindings().size();
        int fieldCount = root.fieldList().size();
        int childCount = panel.getChildren().size();
        createFieldGroups(context, panel, root, binder, context.columnCount());
        try {
            UiItemDetails.createOneToOneDetails(context, panel, root.tableDef());
        } catch (SQLException | RuntimeException ex) {
            panel.getChildren().remove(childCount, panel.getChildren().size());
            undoFields(root, binder, fieldCount, bindingCount);
            throw ex;
        }
    }
    /** Disconnects only the fields created by this layout attempt. */
    private static void undoFields(UiTableInfo info, ItemBinder binder, int fieldCount, int bindingCount) {
        while (binder.bindings().size() > bindingCount) {
            binder.bindings().getLast().close();
        }
        info.fieldList().subList(fieldCount, info.fieldList().size()).clear();
    }
    /** Keeps master fields scrollable while reserving space for the first detail section. */
    private static Region createTopTableContent(UiItemContext context) throws SQLException {
        var scroll = UiFactory.createScrollViewer();
        var panel = UiFactory.createStackPanel();
        panel.setMinWidth(0);
        scroll.setContent(panel);
        var details = UiItemDetails.createFirstLevelDetails(context);
        try {
            createTopGroups(context, panel);
        } catch (SQLException | RuntimeException ex) {
            context.releaseDetailGrids();
            throw ex;
        }
        if (details == null) {
            return scroll;
        }
        // Keep tall branches reachable even when their minimum height exceeds the window.
        var lower = UiFactory.createScrollViewer();
        lower.setContent(details);
        lower.setFitToHeight(true);
        lower.setMinHeight(0);
        lower.setPrefHeight(0);
        VBox.setVgrow(lower, Priority.ALWAYS);
        var root = new VBox(scroll, lower);
        scroll.setMinHeight(0);
        double reserve = Ui.settings().detailGridMinHeight() + 48;
        scroll.maxHeightProperty().bind(Bindings.max(root.heightProperty().divide(2),
                root.heightProperty().subtract(reserve)));
        return root;
    }

    //  ● Construction
    /** Prevents construction of this utility class. */
    private UiItemPage() {
    }

    //  ● Field selection
    /** Recognizes both native and integer-backed Boolean fields. */
    public static boolean isBooleanField(FieldDef field) {
        return field.isBoolean();
    }
    /** Excludes the master link and fields that require a separate editor. */
    public static boolean isDetailGridField(FieldDef field) {
        if (field == null || !field.isBindable() || field.isMemo() || field.isLargeMemo() || field.isImage()) {
            return false;
        }
        var table = field.tableDef();
        return table == null || !table.isDetail() || !Strings.isSameText(field.name(), table.detailField());
    }

    //  ● Columns
    /** Limits the number of visual columns to the supported range. */
    public static int normalizeColumnCount(int count) {
        return Math.clamp(count, 1, 3);
    }
    /** Fits complete columns and gaps, retaining the requested count before the first measurement. */
    public static int getFittedColumnCount(double width, int requested) {
        int limit = normalizeColumnCount(requested);
        if (width <= 0) {
            return limit;
        }
        double columnWidth = Ui.settings().formColumnWidth();
        int count = (int) Math.floor((width - 2 * inset + gap) / (columnWidth + gap));
        return Math.clamp(count, 1, limit);
    }
    /** Splits each nonempty group vertically, leaving large memos for separate expanders. */
    public static Map<String, List<List<FieldDef>>> splitBindableGroups(TableDef table, int columnCount) {
        int count = normalizeColumnCount(columnCount);
        var result = new LinkedHashMap<String, List<List<FieldDef>>>();
        for (var entry : table.getBindableGroups().entrySet()) {
            var fields = entry.getValue().stream().filter(field -> !field.isLargeMemo()).toList();
            if (fields.isEmpty()) {
                continue;
            }
            int run = rowsPerColumn(fields.size(), count);
            var columns = new ArrayList<List<FieldDef>>();
            for (int i = 0; i < count; i++) {
                int start = Math.min(i * run, fields.size());
                columns.add(fields.subList(start, Math.min(start + run, fields.size())));
            }
            result.put(entry.getKey(), columns);
        }
        return result;
    }

    //  ● Field groups
    /** Builds groups before attaching them, undoing only this attempt's bindings on failure. */
    public static void createFieldGroups(UiItemContext context, VBox parent, UiTableInfo info,
                                         ItemBinder binder, int columnCount) throws SQLException {
        int requested = normalizeColumnCount(columnCount);
        int bindingCount = binder.bindings().size();
        int fieldCount = info.fieldList().size();
        var groups = new ArrayList<TitledPane>();
        try {
            for (var entry : splitBindableGroups(info.tableDef(), requested).entrySet()) {
                var root = new FieldColumns(requested);
                for (var column : entry.getValue()) {
                    for (var field : column) {
                        root.getChildren().add(createRow(context, info, binder, field));
                    }
                }
                var group = UiFactory.createExpander(entry.getKey());
                group.setExpanded(Strings.isSameText(entry.getKey(), FieldDef.defaultGroup));
                group.setContent(root);
                groups.add(group);
            }
            for (var field : info.tableDef().getBindableFields()) {
                if (field.isLargeMemo()) {
                    var group = UiFactory.createExpander(field.title());
                    group.setExpanded(false);
                    var edt = UiFactory.createLargeMemoEditor(field, binder);
                    group.setContent(edt);
                    UiItemInfo.addFieldUiInfo(info, field, edt);
                    groups.add(group);
                }
            }
            parent.getChildren().addAll(groups);
        } catch (SQLException | RuntimeException ex) {
            undoFields(info, binder, fieldCount, bindingCount);
            throw ex;
        }
    }

    //  ● Page layout
    /** Adds field groups to the vertical stack supplied by a single-page host. */
    public static void createSinglePageLayout(UiItemContext context) throws SQLException {
        if (!(context.parentControl() instanceof VBox panel)) {
            throw new IllegalArgumentException("A single item page requires a VBox parent.");
        }
        createTopGroups(context, panel);
    }
    /** Creates the localized main tab for a multi-tab page. */
    public static Tab createTopTableTabItem(UiItemContext context) throws SQLException {
        return new Tab(Texts.L("Main"), createTopTableContent(context));
    }
    /** Displays the master section directly when there are no additional tabs. */
    public static void createTabbedTopLayout(UiItemContext context) throws SQLException {
        createTabbedTopLayout(context, List.of());
    }
    /** Places the main tab before any application-supplied tabs. */
    public static void createTabbedTopLayout(UiItemContext context, List<Tab> additionalTabs) throws SQLException {
        if (additionalTabs.isEmpty()) {
            UiFactory.addChild(context.parentControl(), createTopTableContent(context));
            return;
        }
        var tabs = UiFactory.createTabControl();
        tabs.getTabs().add(createTopTableTabItem(context));
        tabs.getTabs().addAll(additionalTabs);
        UiFactory.addChild(context.parentControl(), tabs);
    }
}
