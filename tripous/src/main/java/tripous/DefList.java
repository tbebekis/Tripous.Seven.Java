/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous;

import java.text.Collator;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.NoSuchElementException;
import java.util.Objects;

/** Ordered descriptors with case-insensitive lookup and optional duplicate names. */
public class DefList<T extends IDef> extends TripousList<T> implements IJsonLoadable {
    private final Class<T> itemClass;
    private boolean allowDuplicateNames;

    //  ● Construction
    /** Retains the descriptor type even when the list is empty. */
    public DefList(Class<T> itemClass) {
        this.itemClass = Objects.requireNonNull(itemClass, "itemClass");
    }

    //  ● Validation
    /** Requires a name and applies the current duplicate policy. */
    @Override
    protected void checkAdding(T item) {
        super.checkAdding(item);
        if (item.name() == null || item.name().isBlank()) {
            throw new IllegalArgumentException("A descriptor name is required.");
        }
        if (!allowDuplicateNames && containsName(item.name())) {
            throw new IllegalStateException("Duplicate descriptor name: " + item.name());
        }
    }

    //  ● Lookup
    /** Returns the first matching position or -1. */
    public int indexOfName(String name) {
        for (int i = 0; i < size(); i++) {
            if (get(i).name().equalsIgnoreCase(name)) {
                return i;
            }
        }
        return -1;
    }
    /** Returns whether the list contains a descriptor with this name. */
    public boolean containsName(String name) {
        return indexOfName(name) >= 0;
    }
    /** Returns the first match or null. */
    public T find(String name) {
        int index = indexOfName(name);
        return index < 0 ? null : get(index);
    }
    /** Returns the first match or throws if none exists. */
    public T get(String name) {
        T item = find(name);
        if (item == null) {
            throw new NoSuchElementException("Descriptor not found: " + name);
        }
        return item;
    }
    /** Finds or constructs a descriptor, returning null for a missing or blank name. */
    public T findOrAdd(String name) {
        if (name == null || name.isBlank()) {
            return null;
        }
        T item = find(name);
        if (item == null) {
            try {
                item = itemClass.getConstructor().newInstance();
            } catch (ReflectiveOperationException ex) {
                throw new IllegalStateException("Cannot construct descriptor " + itemClass.getName()
                        + " using a public no-argument constructor.", ex);
            }
            item.setName(name);
            add(item);
        }
        return item;
    }
    /** Resolves each supplied name in order, preserving repeated results and nulls. */
    public List<T> findOrAddRange(String... names) {
        var result = new ArrayList<T>(names.length);
        for (var name : names) {
            result.add(findOrAdd(name));
        }
        return result;
    }

    //  ● Ordering
    /** Inserts before the first matching anchor or returns false if absent. */
    public boolean insertBefore(String beforeName, T item) {
        int index = indexOfName(beforeName);
        if (index < 0) {
            return false;
        }
        add(index, item);
        return true;
    }
    /** Inserts after the first matching anchor or returns false if absent. */
    public boolean insertAfter(String afterName, T item) {
        int index = indexOfName(afterName);
        if (index < 0) {
            return false;
        }
        add(index + 1, item);
        return true;
    }
    /** Sorts by title key using the current formatting locale, preserving the order of equal keys. */
    public void sort() {
        Collator collator = Collator.getInstance(Locale.getDefault(Locale.Category.FORMAT));
        sort(Comparator.comparing(IDef::titleKey, Comparator.nullsFirst(collator)));
    }

    //  ● Descriptors
    /** Validates each descriptor in order. */
    public void checkDescriptors() {
        forEach(IDef::checkDescriptor);
    }
    /** Rebuilds the runtime links of every descriptor. */
    public void updateReferences() {
        forEach(IDef::updateReferences);
    }
    /** Rebuilds references after loading a root list. */
    @Override
    public void jsonLoaded() {
        updateReferences();
    }

    //  ● Properties
    /** Returns the descriptor type used for construction and JSON loading. */
    public Class<T> itemClass() {
        return itemClass;
    }
    /** Returns a live, unmodifiable view. */
    public List<T> readOnlyList() {
        return Collections.unmodifiableList(this);
    }
    /** Returns whether different descriptors may share a name. */
    public boolean allowDuplicateNames() {
        return allowDuplicateNames;
    }
    /** Changes the policy for future additions. */
    public void setAllowDuplicateNames(boolean value) {
        if (allowDuplicateNames != value) {
            allowDuplicateNames = value;
            notifyPropertyChanged("allowDuplicateNames");
        }
    }
}
