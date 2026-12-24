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
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.TreeMap;
import java.util.TreeSet;

import javafx.geometry.Insets;
import javafx.geometry.Orientation;
import javafx.scene.control.Label;
import javafx.scene.control.SplitPane;
import javafx.scene.control.Tab;
import javafx.scene.control.TableView;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import tripous.Strings;
import tripous.data.DataRow;
import tripous.data.FieldDef;
import tripous.data.LocatorMapper;
import tripous.data.TableDef;

/** Builds direct one-to-one field groups and recursive one-to-many sections. */
public final class UiItemDetails {
    //  ● Branches
    /** Applies the parent's preferred order, retaining discovery order for unlisted siblings. */
    private static List<UiDetailTableInfo> children(UiItemContext context, TableDef parent) {
        var result = new ArrayList<UiDetailTableInfo>();
        for (var detail : context.topTableUiInfo().detailList()) {
            if (detail.parentTableDef() == parent) {
                result.add(detail);
            }
        }
        var names = context.moduleDef().detailOrder().get(parent.name());
        if (result.size() > 1 && names != null) {
            var ranks = new TreeMap<String, Integer>(String.CASE_INSENSITIVE_ORDER);
            for (int i = 0; i < names.size(); i++) {
                String name = names.get(i);
                if (!Strings.trim(name).isEmpty()) {
                    ranks.putIfAbsent(name, i);
                }
            }
            result.sort(Comparator.comparingInt(info -> ranks.getOrDefault(info.tableDef().name(), Integer.MAX_VALUE)));
        }
        return result;
    }
    /** Shows a caption for a single child and one tab per child when there are siblings. */
    private static Region createSections(UiItemContext context, List<UiDetailTableInfo> details, boolean firstLevel) {
        if (details.size() == 1) {
            var info = details.getFirst();
            var lbl = new Label(info.tableDef().title());
            lbl.setStyle("-fx-font-weight: bold;");
            BorderPane.setMargin(lbl, new Insets(8, 0, 4, 0));
            var section = new BorderPane(createBranch(context, info, firstLevel));
            section.setTop(lbl);
            return section;
        }
        var tabs = UiFactory.createTabControl();
        for (var detail : details) {
            tabs.getTabs().add(createDetailTabItem(context, detail, firstLevel));
        }
        return tabs;
    }
    /** Splits a parent grid and its descendants vertically, reserving minimum height only at the top. */
    private static Region createBranch(UiItemContext context, UiDetailTableInfo info, boolean firstLevel) {
        var descendants = children(context, info.tableDef());
        var panel = createDetail(info, firstLevel && descendants.isEmpty());
        if (context.gridHandler() instanceof ReferenceContextMenuHost host) {
            info.gridBinder().setMenuHost(host);
        }
        if (context.gridHandler() != null) {
            info.attachCommands(new DetailGridCommands(context, info));
        }
        if (descendants.isEmpty()) {
            return panel;
        }
        var split = new SplitPane();
        split.setOrientation(Orientation.VERTICAL);
        split.getItems().addAll(panel, createSections(context, descendants, false));
        split.setDividerPositions(0.5);
        split.setMinHeight(firstLevel ? 2 * Ui.settings().detailGridMinHeight() + 5 : 0);
        return split;
    }

    //  ● Detail columns
    /** Keeps display snapshots belonging to a lookup out of the locator projection. */
    private static boolean isLookupSnapshot(TableDef table, FieldDef target, IRegistryItemFinder finder) {
        if (Strings.trim(target.snapshotOf()).isEmpty()) {
            return false;
        }
        var parts = target.snapshotOf().split("\\.");
        if (parts.length != 2 || !Strings.isSameText(Strings.trim(parts[1]), "Name")) {
            return false;
        }
        for (var field : table.fields()) {
            if (field.isLookup()) {
                var join = table.findJoinTableByMasterKeyField(field.name());
                var lookup = finder.findLookup(field.lookupSource());
                String alias = join == null ? null : join.alias();
                if (Strings.trim(alias).isEmpty() && lookup != null) {
                    alias = Strings.trim(lookup.tableName()).isEmpty() ? lookup.name() : lookup.tableName();
                }
                if (Strings.isSameText(Strings.trim(parts[0]), alias)) {
                    return true;
                }
            }
        }
        return false;
    }
    /** Expands one reference in mapping order, keeping the key out of the display columns. */
    private static List<GridBinder.ProjectedField> locatorColumns(UiDetailTableInfo info, FieldDef field) {
        var table = info.tableDef();
        var definition = info.registryFinder().findLocator(field.locator());
        if (definition == null) {
            return List.of();
        }
        var plan = new LocatorMapper().createPlan(definition, table, field);
        plan.items().removeIf(item -> item.sourceField().equalsIgnoreCase(definition.keyField()));
        var visible = new TreeSet<String>(String.CASE_INSENSITIVE_ORDER);
        visible.addAll(definition.getListVisibleFields());
        var result = new ArrayList<GridBinder.ProjectedField>();
        for (var item : plan.items()) {
            if (!visible.contains(item.sourceField())) {
                continue;
            }
            var source = definition.fields().find(item.sourceField());
            var target = table.findColumnField(item.targetField());
            if (source != null && UiItemPage.isDetailGridField(target) && !target.isLookup()
                    && !isLookupSnapshot(table, target, info.registryFinder())) {
                result.add(new GridBinder.ProjectedField(item.targetField(),
                        new GridLocator(field, target, definition, source.name(), plan, info.detailReferences())));
            }
        }
        return result;
    }
    /** Preserves declaration order and prevents duplicate local, joined and snapshot columns. */
    private static List<GridBinder.ProjectedField> detailColumns(UiDetailTableInfo info) {
        var table = info.tableDef();
        var result = new ArrayList<GridBinder.ProjectedField>();
        var positions = new TreeMap<String, Integer>(String.CASE_INSENSITIVE_ORDER);
        for (var field : table.getBindableFields()) {
            if (!UiItemPage.isDetailGridField(field) || table.isLocatorSnapshotField(field)
                    || positions.containsKey(field.name())) {
                continue;
            }
            var columns = field.isLocator() ? locatorColumns(info, field) : List.<GridBinder.ProjectedField>of();
            if (columns.isEmpty()) {
                positions.put(field.name(), result.size());
                result.add(new GridBinder.ProjectedField(field.name(), null));
            } else {
                for (var column : columns) {
                    var previous = positions.putIfAbsent(column.name(), result.size());
                    if (previous == null) {
                        result.add(column);
                    } else if (result.get(previous).locator() == null) {
                        // A local display field may precede the reference in declaration order.
                        result.set(previous, column);
                    }
                }
            }
        }
        return result;
    }

    //  ● Construction
    /** Prevents construction of this utility class. */
    private UiItemDetails() {
    }

    //  ● One-to-one fields
    /** Creates grouped editors for the immediate one-to-one children of the master table. */
    public static void createOneToOneDetails(UiItemContext context, VBox parent, TableDef master) throws SQLException {
        if (master != context.topTableUiInfo().tableDef()) {
            return;
        }
        int childCount = parent.getChildren().size();
        int binderCount = context.binders().size();
        var counts = new LinkedHashMap<UiTableInfo, Integer>();
        try {
            for (var info : context.topTableUiInfo().oneToOneList()) {
                if (info.tableDef().master() == master) {
                    counts.put(info, info.fieldList().size());
                    createOneToOneDetail(context, parent, info);
                }
            }
        } catch (SQLException | RuntimeException ex) {
            parent.getChildren().remove(childCount, parent.getChildren().size());
            while (context.binders().size() > binderCount) {
                context.releaseOneToOneBinder(context.binders().getLast());
            }
            counts.forEach((info, count) -> info.fieldList().subList(count, info.fieldList().size()).clear());
            throw ex;
        }
    }
    /** Uses a dedicated binder on the detail's existing work view. */
    public static void createOneToOneDetail(UiItemContext context, VBox parent, UiTableInfo info) throws SQLException {
        var binder = context.createOneToOneBinder(info.tableDef());
        try {
            UiItemPage.createFieldGroups(context, parent, info, binder, context.columnCount());
        } catch (SQLException | RuntimeException ex) {
            context.releaseOneToOneBinder(binder);
            throw ex;
        }
    }

    //  ● Detail grids
    /** Returns the visible grid hierarchy or null for a page with only field groups. */
    public static Region createFirstLevelDetails(UiItemContext context) {
        var details = children(context, context.topTableUiInfo().tableDef());
        try {
            return details.isEmpty() ? null : createSections(context, details, true);
        } catch (RuntimeException ex) {
            context.releaseDetailGrids();
            throw ex;
        }
    }
    /** Creates a tab containing the entire detail branch. */
    public static Tab createDetailTabItem(UiItemContext context, UiDetailTableInfo info, boolean applyMinimumHeight) {
        return new Tab(info.tableDef().title(), createBranch(context, info, applyMinimumHeight));
    }
    /** Creates the grid host and records the view on the corresponding detail entry. */
    public static BorderPane createDetail(UiDetailTableInfo info, boolean applyMinimumHeight) {
        var grid = new TableView<DataRow>();
        grid.setMinHeight(applyMinimumHeight ? Ui.settings().detailGridMinHeight() : 0);
        var panel = new BorderPane(grid);
        panel.setPadding(new Insets(8, 0, 8, 0));
        bindDetailGrid(grid, info);
        var bar = new ToolBar();
        bar.panel().setPadding(new Insets(2, 4, 2, 4));
        info.attachToolBar(panel, bar);
        return panel;
    }
    /** Projects editable detail columns in declaration order, independently of the physical schema. */
    public static void bindDetailGrid(TableView<DataRow> grid, UiDetailTableInfo info) {
        if (info.grid() == grid && info.gridBinder() != null) {
            return;
        }
        var binder = GridBinder.bindProjectedGrid(grid, info, detailColumns(info));
        info.attachGrid(grid, binder);
    }
}
