/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.desktop.fx;

import java.sql.SQLException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Locale;
import java.util.NoSuchElementException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;

import javafx.application.Platform;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.ComboBox;
import javafx.scene.control.DatePicker;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyCodeCombination;
import javafx.scene.input.KeyCombination;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import tripous.Strings;
import tripous.Texts;
import tripous.data.DataColumn;
import tripous.data.DataRow;
import tripous.data.FieldDef;
import tripous.data.LookupItem;

/** Hosts an item layout and supplies its overridable editor factory. */
public class ItemPage extends BorderPane implements IGridHandler, AutoCloseable {
    private final UiItemContext context = new UiItemContext();

    //  ● Editor helpers
    /** Preserves the work column's numeric storage type, including long keys. */
    @SuppressWarnings("unchecked")
    private static TextField createNumberEditor(FieldDef field, ItemBinder binder, DataColumn<?> col) {
        if (!Number.class.isAssignableFrom(col.type())) {
            throw new IllegalArgumentException("Expected a numeric column for " + field.name());
        }
        var edt = new TextField();
        edt.setAlignment(Pos.CENTER_RIGHT);
        binder.bindNumber(edt, (DataColumn<? extends Number>) col, Locale.getDefault(Locale.Category.FORMAT), field);
        return edt;
    }
    /** Binds one logical timestamp even when its parts have separate editors. */
    private static Region createDateTimeEditor(FieldDef field, ItemBinder binder, DataColumn<LocalDateTime> col) {
        return switch (field.dateTimeDisplayMode()) {
            case Default, TimeOnly -> {
                var edt = new TextField();
                binder.bindDateTime(edt, col, field);
                yield edt;
            }
            case DateOnly -> {
                var picker = new DatePicker();
                binder.bindDateTime(picker, col, field);
                yield picker;
            }
            case SeparateDateAndTime -> {
                var picker = new DatePicker();
                picker.setMaxWidth(Double.MAX_VALUE);
                HBox.setHgrow(picker, Priority.ALWAYS);
                var edtTime = new TextField();
                edtTime.setPrefColumnCount(8);
                binder.bindDateTime(picker, edtTime, col, field);
                yield new HBox(6, picker, edtTime);
            }
        };
    }

    //  ● Grid helpers
    /** Runs local completions immediately and marshals remote completions to JavaFX. */
    static void onFx(Runnable action) {
        if (Platform.isFxApplicationThread()) {
            action.run();
        } else {
            Platform.runLater(action);
        }
    }
    /** Rejects commands retained after the page or the originating grid was replaced. */
    private boolean isCurrent(GridCommandContext target) {
        return target instanceof DetailGridCommandContext detail && detail.itemContext() == context
                && detail.detailInfo().grid() == target.grid() && detail.detailInfo().table() == target.table()
                && detail.detailInfo().gridBinder() != null && context.gridHandler() == this;
    }
    /** Restores keyboard navigation after the work view has applied its filter and sort. */
    private void selectRow(GridCommandContext target, DataRow row) {
        if (!isCurrent(target)) {
            return;
        }
        var grid = target.grid();
        if (row != null && target.table().dataView().rows().contains(row) && target.table().trySetCurrentRow(row)) {
            grid.scrollTo(row);
        }
        Ui.post(() -> {
            if (isCurrent(target)) {
                grid.requestFocus();
            }
        });
    }

    //  ● Construction
    /** Connects the layout callback without opening a data source. */
    public ItemPage() {
        context.setGridHandler(this);
        context.setCreateEditorFunc(this::createEditor);
    }

    //  ● Editors
    /** Creates and binds an ordinary field editor. The layout handles check boxes, images and large memos. */
    protected Node createEditor(FieldDef field, ItemBinder binder) throws SQLException {
        var col = UiFactory.getColumn(field, binder);
        Region editor;
        if (field.isLocator()) {
            throw new UnsupportedOperationException("Locator editor unavailable for " + field.name());
        } else if (field.isLookup()) {
            var cbo = new ComboBox<LookupItem>();
            binder.bindLookup(cbo, col, field);
            editor = cbo;
        } else if (field.isDateTime() && col.type() == LocalDateTime.class) {
            editor = createDateTimeEditor(field, binder, UiFactory.typed(col, LocalDateTime.class));
        } else if (field.isDateTime()) {
            var picker = new DatePicker();
            binder.bind(picker, UiFactory.typed(col, LocalDate.class), field);
            editor = picker;
        } else if (field.isNumeric()) {
            editor = createNumberEditor(field, binder, col);
        } else if (field.isMemo()) {
            var edt = new TextArea();
            edt.setWrapText(true);
            edt.setPrefRowCount(Ui.settings().formMemoRowCount());
            binder.bind(edt, UiFactory.typed(col, String.class), field);
            editor = edt;
        } else {
            var edt = new TextField();
            binder.bind(edt, UiFactory.typed(col, String.class), field);
            editor = edt;
        }
        var definition = context.moduleDef();
        if (definition != null && field.tableDef() == definition.table()
                && !Strings.trim(definition.codeProvider()).isEmpty()
                && Strings.isSameText(field.name(), definition.codeFieldName())) {
            editor.getStyleClass().add("code-provider");
        }
        editor.setMaxWidth(Double.MAX_VALUE);
        return editor;
    }

    //  ● Detail grids
    /** Finds a one-to-many detail at any depth by table name, ignoring case. Returns null if absent. */
    public UiDetailTableInfo findDetailInfo(String tableName) {
        var root = context.topTableUiInfo();
        if (root != null && !Strings.trim(tableName).isEmpty()) {
            for (var info : root.detailList()) {
                if (Strings.isSameText(info.tableDef().name(), tableName)) {
                    return info;
                }
            }
        }
        return null;
    }
    /** Returns the requested detail or throws when the page has no such table. */
    public UiDetailTableInfo getDetailInfo(String tableName) {
        var info = findDetailInfo(tableName);
        if (info == null) {
            throw new NoSuchElementException("Detail table not found: " + tableName);
        }
        return info;
    }

    //  ● Grid commands
    /** Supplies the standard detail actions in toolbar order. */
    @Override
    public List<GridCommand> getGridCommands() {
        return List.of(
                new GridCommand(GridActionType.Add, "Add", Texts.L("Add"), Texts.L("Add row (Shift+Insert)"),
                        "table_add.png", new KeyCodeCombination(KeyCode.INSERT, KeyCombination.SHIFT_DOWN)),
                new GridCommand(GridActionType.Delete, "Delete", Texts.L("Delete"), Texts.L("Delete row (Shift+Delete)"),
                        "table_delete.png", new KeyCodeCombination(KeyCode.DELETE, KeyCombination.SHIFT_DOWN)));
    }
    /** Checks the current parent or selection before allowing a detail action. */
    @Override
    public boolean canExecute(GridCommandContext target) {
        if (!isCurrent(target) || context.gridBusy().get() || isDisabled()
                || target.grid().isDisabled() || !target.grid().isEditable()
                || !target.command().isEnabled() || !target.command().isVisible()) {
            return false;
        }
        var tbl = target.table();
        return switch (target.command().actionType()) {
            case Add -> context.module() != null ? context.module().canAddDetailLine(tbl)
                    : tbl.master() != null && tbl.master().currentRow() != null;
            case Delete -> tbl.currentRow() != null
                    && target.grid().getSelectionModel().getSelectedItem() == tbl.currentRow();
            default -> true;
        };
    }
    /** Posts the active cell before dispatching a command to its specific operation. */
    @Override
    public CompletionStage<?> execute(GridCommandContext target) {
        if (!(target instanceof DetailGridCommandContext detail) || !canExecute(target)) {
            return CompletableFuture.completedFuture(null);
        }
        var selected = target.table().currentRow();
        if (!detail.detailInfo().gridBinder().applyPendingEdits()
                || (target.command().actionType() == GridActionType.Delete && selected != target.table().currentRow())) {
            return CompletableFuture.completedFuture(null);
        }
        return switch (target.command().actionType()) {
            case Add -> executeGridAdd(target);
            case Delete -> executeGridDelete(target);
            default -> CompletableFuture.completedFuture(null);
        };
    }
    /** Adds through IDataModule so defaults and inherited keys are applied by the source. */
    public CompletionStage<DataRow> executeGridAdd(GridCommandContext target) {
        if (!canExecute(target) || target.command().actionType() != GridActionType.Add) {
            return CompletableFuture.completedFuture(null);
        }
        var tblMaster = target.table().master();
        var parent = tblMaster.currentRow();
        return context.dataSource().addDetailAsync(target.table()).thenApplyAsync(row -> {
            if (isCurrent(target) && target.table().master() == tblMaster && tblMaster.currentRow() == parent) {
                selectRow(target, row);
            }
            return row;
        }, ItemPage::onFx);
    }
    /** Confirms deletion of the selected work row and keeps the nearest visible row selected. */
    public CompletionStage<Void> executeGridDelete(GridCommandContext target) {
        if (!canExecute(target) || target.command().actionType() != GridActionType.Delete) {
            return CompletableFuture.completedFuture(null);
        }
        var tbl = target.table();
        var row = tbl.currentRow();
        return MessageBox.yesNo(Texts.L("Delete selected row?"), target.grid()).thenAcceptAsync(yes -> {
            if (!yes || !isCurrent(target) || isDisabled() || !target.grid().isEditable()
                    || row == null || tbl.currentRow() != row || target.grid().getSelectionModel().getSelectedItem() != row) {
                return;
            }
            var ds = tbl.dataView();
            int index = ds.rows().indexOf(row);
            if (index >= 0 && tbl.deleteRow(row)) {
                selectRow(target, ds.count() == 0 ? null : ds.rows().get(Math.min(index, ds.count() - 1)));
            }
        }, ItemPage::onFx);
    }

    //  ● Lifetime
    /** Returns the page's binding and layout context. */
    public UiItemContext context() {
        return context;
    }
    /** Releases page bindings without closing the data source. */
    @Override
    public void close() {
        context.close();
    }
}
