/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.desktop.fx;

import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;

import javafx.event.EventTarget;
import javafx.scene.control.Tab;
import javafx.stage.Stage;
import tripous.TypeStore;
import tripous.UserContext;

/** Describes a single opening of a form and retains its result for the caller. */
public class FormContext {
    static {
        TypeStore.register(AppForm.class);
        TypeStore.register(DatabaseWorkbenchForm.class);
        TypeStore.register(ResourceTranslationsForm.class);
    }

    private String formId;
    private String className;
    private String title;
    private FormDisplayMode displayMode = FormDisplayMode.TabItem;
    private EventTarget caller;
    private EventTarget parentControl;
    private AppForm form;
    private ModalResult modalResult = ModalResult.None;
    private Object resultData;
    private Object options;
    private final Map<String, Object> params = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
    private UserContext userContext;
    private Object tag;

    //  ● Private methods
    /** Prevents changing hosts while the form owns the original host's event handlers. */
    private void checkHostChange() {
        if (form != null && form.context() == this) {
            throw new IllegalStateException("The form already has a context.");
        }
    }

    //  ● Construction
    /** Creates an unconfigured context for a form or a specialized context factory. */
    public FormContext() {
    }

    //  ● Factories
    /** Uses the form's Java class name as its default identifier. */
    public static FormContext create(Class<? extends AppForm> type, FormDisplayMode mode) {
        return create(type, mode, null, null);
    }
    /** Records the control or window that requested this opening. */
    public static FormContext create(Class<? extends AppForm> type, FormDisplayMode mode, EventTarget caller) {
        return create(type, mode, caller, null);
    }
    /** Registers an explicitly supplied class for construction through TypeStore. */
    public static FormContext create(Class<? extends AppForm> type, FormDisplayMode mode, EventTarget caller, Object tag) {
        TypeStore.register(type.asSubclass(AppForm.class));
        return create(type.getName(), mode, caller, tag);
    }
    /** Uses a registered type name or alias as the default identifier. */
    public static FormContext create(String className, FormDisplayMode mode) {
        return create(className, mode, null, null);
    }
    /** Creates a named context with its caller. */
    public static FormContext create(String className, FormDisplayMode mode, EventTarget caller) {
        return create(className, mode, caller, null);
    }
    /** Creates a named context with its caller and application data. */
    public static FormContext create(String className, FormDisplayMode mode, EventTarget caller, Object tag) {
        return create(className, className, mode, caller, tag);
    }
    /** Allows separate openings of the same form class. */
    public static FormContext create(String formId, String className, FormDisplayMode mode) {
        return create(formId, className, mode, null, null);
    }
    /** Creates an identified opening with its caller. */
    public static FormContext create(String formId, String className, FormDisplayMode mode, EventTarget caller) {
        return create(formId, className, mode, caller, null);
    }
    /** Creates an identified opening without constructing or starting the form. */
    public static FormContext create(String formId, String className, FormDisplayMode mode, EventTarget caller, Object tag) {
        var context = new FormContext();
        context.setClassName(className);
        context.setFormId(formId);
        context.setDisplayMode(mode);
        context.setCaller(caller);
        context.setTag(tag);
        return context;
    }
    /** Returns the same form for the lifetime of this opening. Call on the JavaFX thread. */
    public AppForm createForm() {
        AppForm.checkFxThread();
        if (form == null) {
            setForm(TypeStore.createInstance(className, AppForm.class));
        }
        return form;
    }

    //  ● Identity and hosting
    /** Returns the explicit identifier or the registered class name. */
    public String formId() {
        return formId == null || formId.isBlank() ? className : formId;
    }
    /** Sets the workspace identifier for this opening. */
    public FormContext setFormId(String value) {
        formId = value;
        return this;
    }
    /** Returns the type name used by TypeStore. */
    public String className() {
        return className;
    }
    /** Supplies the type to construct before the first creation. */
    protected void setClassName(String value) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException("A form class name is required.");
        }
        className = value;
    }
    /** Returns the initial title or the form identifier. */
    public String title() {
        return title == null || title.isBlank() ? formId() : title;
    }
    /** Sets the title copied to the form during setup. */
    public FormContext setTitle(String value) {
        title = value;
        return this;
    }
    /** Returns the requested hosting mode. */
    public FormDisplayMode displayMode() {
        return displayMode;
    }
    /** Selects tab or dialog hosting before setup. */
    public FormContext setDisplayMode(FormDisplayMode value) {
        checkHostChange();
        displayMode = Objects.requireNonNull(value, "display mode");
        return this;
    }
    /** Returns the requesting node or window, if supplied. */
    public EventTarget caller() {
        return caller;
    }
    /** Records the origin of the request. */
    protected void setCaller(EventTarget value) {
        caller = value;
    }
    /** Returns the optional JavaFX tab or dialog stage. */
    public EventTarget parentControl() {
        return parentControl;
    }
    /** Supplies the host before setup. The form may also be used without a host. */
    public FormContext setParentControl(EventTarget value) {
        checkHostChange();
        if (value != null && !(value instanceof Tab || value instanceof Stage)) {
            throw new IllegalArgumentException("The form host must be a Tab or Stage.");
        }
        parentControl = value;
        return this;
    }
    /** Returns the created form or null before creation. */
    public AppForm form() {
        return form;
    }
    /** Records the single form associated with this opening. */
    protected void setForm(AppForm value) {
        if (form != null && form != value) {
            throw new IllegalStateException("The context already belongs to another form.");
        }
        form = Objects.requireNonNull(value, "form");
    }

    //  ● Results and application data
    /** Returns the accepted dialog outcome. */
    public ModalResult modalResult() {
        return modalResult;
    }
    /** Publishes the dialog outcome after the close check succeeds. */
    void setModalResult(ModalResult value) {
        modalResult = value;
    }
    /** Reports whether the dialog was accepted. */
    public boolean result() {
        return modalResult == ModalResult.Ok;
    }
    /** Returns the payload supplied by the form. */
    public Object resultData() {
        return resultData;
    }
    /** Sets the payload returned to the caller. */
    public FormContext setResultData(Object value) {
        resultData = value;
        return this;
    }
    /** Returns the startup options. */
    public Object options() {
        return options;
    }
    /** Supplies options processed at initialization. */
    public FormContext setOptions(Object value) {
        options = value;
        return this;
    }
    /** Returns the live parameters for this opening. */
    public Map<String, Object> params() {
        return params;
    }
    /** Returns the current user's context, if supplied. */
    public UserContext userContext() {
        return userContext;
    }
    /** Associates the opening with an application user. */
    public FormContext setUserContext(UserContext value) {
        userContext = value;
        return this;
    }
    /** Returns caller-defined information. */
    public Object tag() {
        return tag;
    }
    /** Retains caller-defined information. */
    public FormContext setTag(Object value) {
        tag = value;
        return this;
    }
}
