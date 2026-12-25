/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.desktop.fx;

import java.sql.SQLException;
import java.util.EnumSet;
import java.util.NoSuchElementException;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.function.Function;

import javafx.event.EventTarget;
import tripous.Strings;
import tripous.TypeStore;
import tripous.data.DataModule;
import tripous.data.IDataModule;
import tripous.data.ModuleDef;

/** Resolves the definitions and working data for a single data form opening. */
public class DataFormContext extends FormContext {
    private final String registryName;
    private final FormDef formDef;
    private final ModuleDef moduleDef;
    private final IRegistryItemFinder registryFinder;
    private IDataModule dataSource;
    private Function<String, CompletionStage<IDataModule>> referenceDataSourceFactory;
    private DataFormAction startAction = DataFormAction.List;
    private boolean forceReadOnly;
    private EnumSet<DataFormAction> invalidActions = EnumSet.noneOf(DataFormAction.class);
    private Object rowId;

    //  ● Construction
    /** Resolves both definitions through the same finder before allocating any module. */
    private DataFormContext(String formId, String name, EventTarget caller, IRegistryItemFinder finder) {
        if (Strings.trim(name).isEmpty()) {
            throw new IllegalArgumentException("A form registry name is required.");
        }
        registryName = name;
        registryFinder = Objects.requireNonNull(finder, "registry finder");
        formDef = finder.findForm(name);
        if (formDef == null) {
            throw new NoSuchElementException("Form '" + name + "' was not found.");
        }
        if (Strings.trim(formDef.module()).isEmpty()) {
            throw new TripousDesktopException("Form '" + name + "' has no module.");
        }
        moduleDef = finder.findModule(formDef.module());
        if (moduleDef == null) {
            throw new NoSuchElementException("Module '" + formDef.module() + "' was not found for form '" + name + "'.");
        }
        setFormId(formId);
        setClassName(formDef.className());
        setCaller(caller == null ? Ui.mainWindow() : caller);
        setTitle(formDef.title());
    }

    //  ● Local openings
    /** Creates a local module using the registered form name as the opening identifier. */
    public static DataFormContext create(String name) throws SQLException {
        return create(name, name, (EventTarget) null);
    }
    /** Creates a local module for the requesting control or window. */
    public static DataFormContext create(String name, EventTarget caller) throws SQLException {
        return create(name, name, caller);
    }
    /** Gives a separate opening of a registered form its own identifier. */
    public static DataFormContext create(String formId, String name) throws SQLException {
        return create(formId, name, (EventTarget) null);
    }
    /** Creates the configured module after resolving the form and module definitions. */
    public static DataFormContext create(String formId, String name, EventTarget caller) throws SQLException {
        var context = new DataFormContext(formId, name, caller, StaticRegistryItemFinder.INSTANCE);
        context.dataSource = context.moduleDef.create();
        return context;
    }
    /** Uses a module already initialized by the application. */
    public static DataFormContext create(String name, DataModule module) {
        return create(name, module, null);
    }
    /** Checks the supplied local module against the registered form. */
    public static DataFormContext create(String name, DataModule module, EventTarget caller) {
        Objects.requireNonNull(module, "module");
        var context = new DataFormContext(name, name, caller, StaticRegistryItemFinder.INSTANCE);
        var definition = module.moduleDef();
        if (definition == null) {
            throw new IllegalArgumentException("Form '" + name + "' requires module '" + context.moduleDef.name() + "'.");
        }
        if (!Strings.isSameText(context.moduleDef.name(), definition.name())) {
            throw new TripousDesktopException("Form '" + name + "' cannot use module '" + definition.name() + "'.");
        }
        context.dataSource = module;
        return context;
    }

    //  ● Supplied sources
    /** Uses the application registries with a supplied local or remote source. */
    public static DataFormContext createWithDataSource(String name, IDataModule source) {
        return createWithDataSource(name, source, null);
    }
    /** Records the caller without constructing another module. */
    public static DataFormContext createWithDataSource(String name, IDataModule source, EventTarget caller) {
        return createWithDataSource(name, source, caller, StaticRegistryItemFinder.INSTANCE);
    }
    /** Keeps private definitions and the supplied data source scoped to this opening. */
    public static DataFormContext createWithDataSource(String name, IDataModule source, EventTarget caller,
                                                       IRegistryItemFinder finder) {
        Objects.requireNonNull(source, "data source");
        var context = new DataFormContext(name, name, caller, finder);
        context.dataSource = source;
        return context;
    }

    //  ● Form creation
    /** Constructs the registered data form once on the JavaFX thread. */
    @Override
    public DataForm createForm() {
        AppForm.checkFxThread();
        if (form() == null) {
            setForm(TypeStore.createInstance(className(), DataForm.class));
        }
        return dataForm();
    }
    /** Prevents a plain application form from claiming a data form opening. */
    @Override
    protected void setForm(AppForm value) {
        super.setForm(DataForm.class.cast(value));
    }
    /** Opens the registered form in list mode. */
    public static CompletionStage<DataFormContext> showFormModal(String name) {
        return showFormModal(name, DataFormAction.List);
    }
    /** Opens the registered form with an explicit initial action. */
    public static CompletionStage<DataFormContext> showFormModal(String name, DataFormAction action) {
        return showFormModal(name, action, null);
    }
    /** Supplies a typed row identifier for the initial action. */
    public static CompletionStage<DataFormContext> showFormModal(String name, DataFormAction action, Object rowId) {
        return showFormModal(name, action, rowId, null);
    }
    /** Returns the opening after the modal form closes, preserving its result for the caller. */
    public static CompletionStage<DataFormContext> showFormModal(String name, DataFormAction action, Object rowId,
                                                                 EventTarget caller) {
        AppForm.checkFxThread();
        try {
            Objects.requireNonNull(action, "start action");
            var context = create(name, caller).setStartAction(action).setRowId(rowId);
            return AppFormDialog.showModalDataForm(context).whenComplete((result, failure) -> {
                if (failure != null) {
                    context.module().close();
                }
            });
        } catch (SQLException | RuntimeException failure) {
            return CompletableFuture.failedStage(failure);
        }
    }

    //  ● Definitions and sources
    /** Returns the name used to find the form definition. */
    public String registryName() {
        return registryName;
    }
    /** Returns the form definition resolved for this opening. */
    public FormDef formDef() {
        return formDef;
    }
    /** Returns the module definition even when the data source is remote. */
    public ModuleDef moduleDef() {
        return moduleDef;
    }
    /** Returns the finder shared by this form and its reference dialogs. */
    public IRegistryItemFinder registryFinder() {
        return registryFinder;
    }
    /** Returns the source supplying the list and item work tables. */
    public IDataModule dataSource() {
        return dataSource;
    }
    /** Returns the local module or null for a remote source. */
    public DataModule module() {
        return dataSource instanceof DataModule local ? local : null;
    }
    /** Returns the created form or null before creation. */
    public DataForm dataForm() {
        return (DataForm) form();
    }
    /** Returns the optional asynchronous source factory for reference forms. */
    public Function<String, CompletionStage<IDataModule>> referenceDataSourceFactory() {
        return referenceDataSourceFactory;
    }
    /** Supplies a source factory keyed by the reference form registry name. */
    public DataFormContext setReferenceDataSourceFactory(Function<String, CompletionStage<IDataModule>> value) {
        referenceDataSourceFactory = value;
        return this;
    }

    //  ● Opening options
    /** Returns the first action, List by default. */
    public DataFormAction startAction() {
        return startAction;
    }
    /** Selects one initial action. */
    public DataFormContext setStartAction(DataFormAction value) {
        startAction = Objects.requireNonNull(value, "start action");
        return this;
    }
    /** Reports whether this opening requires a read-only form. */
    public boolean forceReadOnly() {
        return forceReadOnly;
    }
    /** Restricts this opening without changing its registered definition. */
    public DataFormContext setForceReadOnly(boolean value) {
        forceReadOnly = value;
        return this;
    }
    /** Returns a copy of the actions excluded from this opening. */
    public EnumSet<DataFormAction> invalidActions() {
        return invalidActions.clone();
    }
    /** Copies the exclusions, treating None as an empty mask. */
    public DataFormContext setInvalidActions(EnumSet<DataFormAction> value) {
        invalidActions = Objects.requireNonNull(value, "invalid actions").clone();
        invalidActions.remove(DataFormAction.None);
        return this;
    }
    /** Returns the requested row identifier in its original type. */
    public Object rowId() {
        return rowId;
    }
    /** Supplies the identifier used by the initial action. */
    public DataFormContext setRowId(Object value) {
        rowId = value;
        return this;
    }
}
