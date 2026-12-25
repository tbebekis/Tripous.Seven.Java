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
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.NoSuchElementException;
import java.util.Objects;
import java.util.function.Supplier;

import javafx.scene.control.CheckBox;
import javafx.scene.control.ComboBox;
import javafx.scene.control.DatePicker;
import javafx.scene.control.ListView;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.scene.image.ImageView;
import tripous.data.DataColumn;
import tripous.data.DataRow;
import tripous.data.DataView;
import tripous.data.DateTimeDisplayMode;
import tripous.data.FieldDef;
import tripous.data.LookupItem;
import tripous.data.LookupSource;

/** Owns the field bindings for one item view on the JavaFX application thread. */
public final class ItemBinder implements AutoCloseable {
    private final DataView DS;
    private final IRegistryItemFinder registryFinder;
    private final List<FieldBinding<?>> fields = new ArrayList<>();
    private final List<Binding> bindings = Collections.unmodifiableList(fields);
    private final List<FieldBinding<?>> fieldBindings = Collections.unmodifiableList(fields);
    private boolean closed;
    private boolean pageReadOnly;
    private boolean inserting = true;

    //  ● Private methods
    /** Rejects operations after the form has released this binder. */
    private void checkOpen() {
        if (closed) {
            throw new IllegalStateException("ItemBinder is closed.");
        }
    }
    /** Checks the lifetime before the factory installs any listeners. */
    private Binding bindField(FieldDef definition, Supplier<Binding> factory) {
        checkOpen();
        return own(definition, (FieldBinding<?>) factory.get());
    }
    /** Applies field metadata and tracks a successfully initialized binding. */
    private Binding own(FieldDef definition, FieldBinding<?> field) {
        field.manage(definition, () -> fields.remove(field), pageReadOnly, inserting);
        fields.add(field);
        return field;
    }

    //  ● Construction
    /** Uses the supplied view for the lifetime of this binder. */
    public ItemBinder(DataView ds) {
        this(ds, StaticRegistryItemFinder.INSTANCE);
    }
    /** Uses the same definition finder as the owning item context. */
    ItemBinder(DataView ds, IRegistryItemFinder finder) {
        DS = Objects.requireNonNull(ds, "data source");
        registryFinder = Objects.requireNonNull(finder, "finder");
    }

    //  ● Properties
    /** Returns the shared view without transferring ownership. */
    public DataView dataSource() {
        return DS;
    }
    /** Returns the current row or null when the view has no current row. */
    public DataRow currentRow() {
        return DS.current();
    }
    /** Returns a live, read-only view of the open field bindings in registration order. */
    public List<Binding> bindings() {
        return bindings;
    }
    /** Exposes the same live, read-only bindings with field and editor metadata. */
    public List<FieldBinding<?>> fieldBindings() {
        return fieldBindings;
    }

    //  ● Field binding
    /** Binds a single-line text editor. */
    public Binding bind(TextField edt, DataColumn<String> col) {
        return bind(edt, col, null);
    }
    /** Binds the TextField with optional field metadata. */
    public Binding bind(TextField edt, DataColumn<String> col, FieldDef field) {
        return bindField(field, () -> new TextBinding<>(edt, DS, col,
                text -> field != null && text.isBlank() ? null : text, value -> value));
    }
    /** Binds a numeric editor using the application locale. */
    public <T extends Number> Binding bindNumber(TextField edt, DataColumn<T> col, Locale locale) {
        return bindNumber(edt, col, locale, null);
    }
    /** Binds the TextField with optional field metadata. */
    public <T extends Number> Binding bindNumber(TextField edt, DataColumn<T> col, Locale locale, FieldDef field) {
        return bindField(field, () -> FieldFormats.bindNumber(edt, DS, col, locale, field));
    }
    /** Binds a multiline text editor. */
    public Binding bind(TextArea edt, DataColumn<String> col) {
        return bind(edt, col, null);
    }
    /** Binds the TextArea with optional field metadata. */
    public Binding bind(TextArea edt, DataColumn<String> col, FieldDef field) {
        return bindField(field, () -> new TextBinding<>(edt, DS, col,
                text -> field != null && text.isBlank() ? null : text, value -> value));
    }
    /** Binds a boolean check box. */
    public Binding bind(CheckBox ch, DataColumn<Boolean> col) {
        return bind(ch, col, null);
    }
    /** Binds the CheckBox with optional field metadata. */
    public <T> Binding bind(CheckBox ch, DataColumn<T> col, FieldDef field) {
        return bindField(field, () -> new CheckBoxBinding<>(ch, DS, col, field));
    }
    /** Binds a date picker. */
    public Binding bind(DatePicker picker, DataColumn<LocalDate> col) {
        return bind(picker, col, null);
    }
    /** Binds the DatePicker with optional field metadata. */
    public Binding bind(DatePicker picker, DataColumn<LocalDate> col, FieldDef field) {
        return bindField(field, () -> new DatePickerBinding(picker, DS, col, field));
    }
    /** Binds a combo box that stores the selected value directly. */
    public <T> Binding bind(ComboBox<T> cbo, DataColumn<T> col, List<? extends T> items) {
        return bind(cbo, col, items, null);
    }
    /** Applies field constraints to a list-only combo box. */
    public <T> Binding bind(ComboBox<T> cbo, DataColumn<T> col, List<? extends T> items, FieldDef field) {
        return bindField(field, () -> Binder.bind(cbo, DS, col, items));
    }
    /** Binds a list that stores the selected value directly. */
    public <T> Binding bind(ListView<T> lbo, DataColumn<T> col, List<? extends T> items) {
        return bind(lbo, col, items, null);
    }
    /** Applies field constraints to a single-selection list. */
    public <T> Binding bind(ListView<T> lbo, DataColumn<T> col, List<? extends T> items, FieldDef field) {
        return bindField(field, () -> Binder.bind(lbo, DS, col, items));
    }
    /** Displays a byte array or local file path from the current row. */
    public Binding bindImage(ImageView view, DataColumn<?> col) {
        return bindImage(view, col, null);
    }
    /** Binds an image field for display only, leaving validation to the editing controls. */
    public Binding bindImage(ImageView view, DataColumn<?> col, FieldDef field) {
        return bindField(field, () -> Binder.bindImage(view, DS, col));
    }
    /** Binds a combo box that stores the selected lookup key. */
    public <T> Binding bind(ComboBox<DataRow> cbo, DataColumn<T> col, DataView dsChoices,
                            DataColumn<T> colValue, DataColumn<String> colDisplay) {
        return bind(cbo, col, dsChoices, colValue, colDisplay, null);
    }
    /** Binds the ComboBox with optional field metadata. */
    public <T> Binding bind(ComboBox<DataRow> cbo, DataColumn<T> col, DataView dsChoices,
                            DataColumn<T> colValue, DataColumn<String> colDisplay, FieldDef field) {
        return bindField(field, () -> Binder.bind(cbo, DS, col, dsChoices, colValue, colDisplay));
    }
    /** Binds a list that stores the selected lookup key. */
    public <T> Binding bind(ListView<DataRow> lbo, DataColumn<T> col, DataView dsChoices,
                            DataColumn<T> colValue, DataColumn<String> colDisplay) {
        return bind(lbo, col, dsChoices, colValue, colDisplay, null);
    }
    /** Binds the ListView with optional field metadata. */
    public <T> Binding bind(ListView<DataRow> lbo, DataColumn<T> col, DataView dsChoices,
                            DataColumn<T> colValue, DataColumn<String> colDisplay, FieldDef field) {
        return bindField(field, () -> Binder.bind(lbo, DS, col, dsChoices, colValue, colDisplay));
    }

    //  ● Date-time fields
    /** Binds a single editor using the application date-time pattern. */
    public Binding bindDateTime(TextField edt, DataColumn<LocalDateTime> col) {
        return bindDateTime(edt, col, null);
    }
    /** Binds a Default or TimeOnly field to a text editor. */
    public Binding bindDateTime(TextField edt, DataColumn<LocalDateTime> col, FieldDef field) {
        return bindField(field, () -> FieldFormats.bindDateTime(edt, DS, col, field));
    }
    /** Binds a DateOnly field to a date picker. Edited dates are stored at midnight. */
    public Binding bindDateTime(DatePicker picker, DataColumn<LocalDateTime> col, FieldDef field) {
        if (field == null || field.dateTimeDisplayMode() != DateTimeDisplayMode.DateOnly) {
            throw new IllegalArgumentException("A date picker alone requires DateOnly.");
        }
        return bindField(field, () -> new DatePartsBinding(picker, null, DS, col));
    }
    /** Binds two editors to one SeparateDateAndTime field and posts a single combined value. */
    public Binding bindDateTime(DatePicker picker, TextField edtTime, DataColumn<LocalDateTime> col, FieldDef field) {
        if (field == null || field.dateTimeDisplayMode() != DateTimeDisplayMode.SeparateDateAndTime) {
            throw new IllegalArgumentException("Two editors require SeparateDateAndTime.");
        }
        Objects.requireNonNull(edtTime, "time editor");
        return bindField(field, () -> new DatePartsBinding(picker, edtTime, DS, col));
    }

    //  ● Locators
    /** Binds a registered locator to the reference key and its mapped work columns. */
    public Binding bind(LocatorBox box, FieldDef field) {
        return bind(box, field, null);
    }
    /** Installs a page-provided search only for the lifetime of this binding. */
    Binding bind(LocatorBox box, FieldDef field, IDetailReferenceSource provider) {
        checkOpen();
        Objects.requireNonNull(box, "box");
        Objects.requireNonNull(field, "field");
        if (!field.isLocator() || field.tableDef() == null) {
            throw new IllegalArgumentException("Expected a table field with a locator: " + field.name());
        }
        var definition = registryFinder.findLocator(field.locator());
        if (definition == null) {
            throw new NoSuchElementException("Descriptor not found: " + field.locator());
        }
        return own(field, new LocatorBinding<>(box, DS, UiFactory.getColumn(field, this), field, definition, provider));
    }

    //  ● Lookup sources
    /** Resolves the lookup named by the field through this opening's finder. */
    public <T> Binding bindLookup(ComboBox<LookupItem> cbo, DataColumn<T> col, FieldDef field) throws SQLException {
        Objects.requireNonNull(field, "field");
        if (!field.isLookup()) {
            throw new IllegalArgumentException("The field has no lookup source: " + field.name());
        }
        return bindLookup(cbo, col, field.lookupSource(), field);
    }
    /** Creates an independent source from a registered lookup definition. */
    public <T> Binding bindLookup(ComboBox<LookupItem> cbo, DataColumn<T> col, String name) throws SQLException {
        return bindLookup(cbo, col, name, null);
    }
    /** Uses an explicit registered lookup name and the supplied field's snapshot mappings. */
    public <T> Binding bindLookup(ComboBox<LookupItem> cbo, DataColumn<T> col, String name,
                                  FieldDef field) throws SQLException {
        checkOpen();
        if (name == null || name.isBlank()) {
            throw new IllegalArgumentException("A lookup name is required.");
        }
        var definition = registryFinder.findLookup(name);
        if (definition == null) {
            throw new NoSuchElementException("Descriptor not found: " + name);
        }
        return bindLookup(cbo, col, definition.create(), field);
    }
    /** Binds an existing source, including a list loaded by the application. */
    public <T> Binding bindLookup(ComboBox<LookupItem> cbo, DataColumn<T> col, LookupSource source) throws SQLException {
        return bindLookup(cbo, col, source, null);
    }
    /** Uses a form-owned source and copies snapshots only on accepted user selections. */
    public <T> Binding bindLookup(ComboBox<LookupItem> cbo, DataColumn<T> col, LookupSource source,
                                  FieldDef field) throws SQLException {
        checkOpen();
        return own(field, new LookupSourceBinding<>(cbo, DS, col, source, field));
    }

    //  ● Synchronization
    /** Updates all managed editors, including both parts of a split timestamp. */
    void setPageReadOnly(boolean value, boolean insertMode) {
        checkOpen();
        pageReadOnly = value;
        inserting = insertMode;
        for (var field : List.copyOf(fields)) {
            field.setPageReadOnly(value, insertMode);
        }
    }
    /** Reloads every editor from the current row, discarding unposted input. */
    public void refresh() {
        checkOpen();
        for (var field : List.copyOf(fields)) {
            field.refresh();
        }
    }
    /** Checks for unposted input without changing the row. */
    boolean hasPendingEdits() {
        return fields.stream().anyMatch(FieldBinding::hasPendingEdit);
    }
    /** Stops at the first invalid editor, preserving its input and any earlier successful edits. */
    public boolean applyPendingEdits() {
        checkOpen();
        for (var field : List.copyOf(fields)) {
            if (!field.applyItemEdit()) {
                return false;
            }
        }
        return true;
    }

    //  ● Lifecycle
    /** Disconnects all fields without posting edits. The binder can be reused while open. */
    public void clear() {
        for (var field : List.copyOf(fields)) {
            field.close();
        }
    }
    /** Permanently releases the bindings and leaves the view open. */
    @Override
    public void close() {
        closed = true;
        clear();
    }
}
