/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous;

import java.util.Objects;

/** Base descriptor with change notifications and JSON-based copying. */
public class BaseDef extends PropertyChangedSupport implements IDef, IJsonLoadable {
    /** Explicit name before applying the class name fallback. */
    protected String assignedName;
    /** Explicit title key before applying the name fallback. */
    protected String assignedTitleKey;
    private Object tag;

    //  ● Construction
    /** Creates a descriptor without an explicit name or title key. */
    public BaseDef() {
    }
    /** Creates a fresh descriptor of the same type. Override for custom construction. */
    public BaseDef createNew() {
        try {
            return getClass().getConstructor().newInstance();
        } catch (ReflectiveOperationException ex) {
            throw new IllegalStateException("Cannot construct " + getClass().getName()
                    + ". Provide a public no-argument constructor or override createNew().", ex);
        }
    }

    //  ● Operations
    /** Requires an explicit name even when the class name is available for display. */
    @Override
    public void checkDescriptor() {
        if (assignedName == null || assignedName.isBlank()) {
            throw new IllegalStateException(getClass().getSimpleName() + " must have a name.");
        }
    }
    /** Copies serialized data while preserving this descriptor's tag and listeners. */
    @Override
    public void assign(IDef source) {
        Objects.requireNonNull(source, "source");
        if (source == this) {
            return;
        }
        Json.populateObjectCore(this, Json.serialize(source), null);
        // JSON contains effective values. Restore unset keys before rebuilding references.
        if (source instanceof BaseDef descriptor) {
            setName(descriptor.assignedName);
            setTitleKey(descriptor.assignedTitleKey);
        }
        jsonLoaded();
    }
    /** Copies the descriptor into a new instance of its runtime type. */
    @Override
    public BaseDef clone() {
        var result = createNew();
        result.assign(this);
        return result;
    }
    /** Restores the defaults supplied by the concrete descriptor. */
    @Override
    public void clear() {
        assign(createNew());
    }
    /** Allows derived descriptors to restore links between loaded objects. */
    @Override
    public void updateReferences() {
    }
    /** Rebuilds references after the root descriptor has loaded. */
    @Override
    public void jsonLoaded() {
        updateReferences();
    }
    /** Returns the effective name. */
    @Override
    public String toString() {
        return name();
    }

    //  ● Properties
    /** Returns the explicit name or the fully qualified class name. */
    @Override
    public String name() {
        return assignedName == null || assignedName.isBlank() ? getClass().getName() : assignedName;
    }
    /** Sets the name and notifies listeners of dependent properties. */
    @Override
    public void setName(String value) {
        if (!Objects.equals(assignedName, value)) {
            assignedName = value;
            notifyPropertyChanged("name");
            notifyPropertyChanged("titleKey");
            notifyPropertyChanged("title");
        }
    }
    /** Resolves the title key, using the descriptor name by default. */
    protected String getTitleKey() {
        return isTitleKeyEmpty() ? name() : assignedTitleKey;
    }
    /** Returns the effective localization key. */
    @Override
    public String titleKey() {
        return getTitleKey();
    }
    /** Sets the explicit title key and notifies listeners of the title change. */
    @Override
    public void setTitleKey(String value) {
        if (!Objects.equals(assignedTitleKey, value)) {
            assignedTitleKey = value;
            notifyPropertyChanged("titleKey");
            notifyPropertyChanged("title");
        }
    }
    /** Returns whether the descriptor has no explicit title key. */
    @JsonIgnore
    public boolean isTitleKeyEmpty() {
        return assignedTitleKey == null || assignedTitleKey.isBlank();
    }
    /** Returns the display title. */
    @Override
    @JsonIgnore
    public String title() {
        // TODO: Resolve the title key through Texts.L when localization is available.
        return titleKey();
    }
    /** Returns the runtime application data. */
    @Override
    @JsonIgnore
    public Object tag() {
        return tag;
    }
    /** Attaches application data for the lifetime of this instance. */
    public void setTag(Object value) {
        tag = value;
    }
    /** Returns whether this descriptor is intended for serialization. */
    @JsonIgnore
    public boolean isSerializable() {
        return true;
    }
}
