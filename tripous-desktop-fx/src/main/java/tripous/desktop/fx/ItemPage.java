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
import java.util.Locale;

import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.ComboBox;
import javafx.scene.control.DatePicker;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import tripous.Strings;
import tripous.data.DataColumn;
import tripous.data.FieldDef;
import tripous.data.LookupItem;

/** Hosts an item layout and supplies its overridable editor factory. */
public class ItemPage extends BorderPane implements AutoCloseable {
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

    //  ● Construction
    /** Connects the layout callback without opening a data source. */
    public ItemPage() {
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
