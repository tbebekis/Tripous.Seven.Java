/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous;

import java.util.AbstractList;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Objects;
import java.util.RandomAccess;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;

/** Observable list of distinct, non-null items. Bulk additions report each insertion. */
public class TripousList<T> extends AbstractList<T> implements RandomAccess {
    private final ArrayList<T> items = new ArrayList<>();
    private final PropertyChangedSupport properties = new PropertyChangedSupport(this);
    private final CopyOnWriteArrayList<Consumer<CollectionChangedArgs<T>>> listeners = new CopyOnWriteArrayList<>();

    //  ● Storage
    /** Inserts a validated item or restores an existing member during sorting. */
    private void insertMember(int index, T item) {
        items.add(index, item);
        modCount++;
        notifyCollectionChanged(new CollectionChangedArgs<>(this, CollectionChangeAction.Add, index, null, item));
        notifyPropertyChanged("size");
    }

    //  ● Construction
    /** Creates an empty list. */
    public TripousList() {
    }

    //  ● Validation
    /** Rejects null and equal items before insertion or replacement. */
    protected void checkAdding(T item) {
        Objects.requireNonNull(item, "item");
        if (items.contains(item)) {
            throw new IllegalStateException("The item is already in the collection.");
        }
    }
    /** Allows subclasses to reject removal or replacement. */
    protected void checkRemoving(T item) {
    }

    //  ● Subscriptions
    /** Subscribes to list changes in registration order. */
    public final void addCollectionChangedListener(Consumer<CollectionChangedArgs<T>> listener) {
        listeners.add(Objects.requireNonNull(listener, "listener"));
    }
    /** Removes one matching list subscription. */
    public final void removeCollectionChangedListener(Consumer<CollectionChangedArgs<T>> listener) {
        listeners.remove(listener);
    }
    /** Subscribes to changes of size and other list properties. */
    public final void addPropertyChangedListener(Consumer<PropertyChangedArgs> listener) {
        properties.addPropertyChangedListener(listener);
    }
    /** Removes one matching property subscription. */
    public final void removePropertyChangedListener(Consumer<PropertyChangedArgs> listener) {
        properties.removePropertyChangedListener(listener);
    }

    //  ● Notifications
    /** Reports a change synchronously after the list has been updated. */
    protected void notifyCollectionChanged(CollectionChangedArgs<T> args) {
        for (var listener : listeners) {
            listener.accept(args);
        }
    }
    /** Reports a property change with the list as its source. */
    protected void notifyPropertyChanged(String propertyName) {
        properties.notifyPropertyChanged(propertyName);
    }

    //  ● Access
    /** Returns the current number of items. */
    @Override
    public int size() {
        return items.size();
    }
    /** Returns the item at the given index. */
    @Override
    public T get(int index) {
        return items.get(index);
    }

    //  ● Changes
    /** Inserts a validated item and reports its position. */
    @Override
    public void add(int index, T item) {
        Objects.checkIndex(index, size() + 1);
        checkAdding(item);
        insertMember(index, item);
    }
    /** Checks both items before replacing a different instance. */
    @Override
    public T set(int index, T item) {
        T old = items.get(index);
        if (old != item) {
            checkRemoving(old);
            checkAdding(item);
            items.set(index, item);
            notifyCollectionChanged(new CollectionChangedArgs<>(this, CollectionChangeAction.Replace, index, old, item));
        }
        return old;
    }
    /** Removes and returns the checked item. */
    @Override
    public T remove(int index) {
        T item = items.get(index);
        checkRemoving(item);
        items.remove(index);
        modCount++;
        notifyCollectionChanged(new CollectionChangedArgs<>(this, CollectionChangeAction.Remove, index, item, null));
        notifyPropertyChanged("size");
        return item;
    }
    /** Clears without individual removal checks and sends a single reset. */
    @Override
    public void clear() {
        if (!items.isEmpty()) {
            items.clear();
            modCount++;
            notifyCollectionChanged(new CollectionChangedArgs<>(this, CollectionChangeAction.Reset, -1, null, null));
            notifyPropertyChanged("size");
        }
    }
    /** Checks every removal before clearing any item. */
    public void clearWithCheck() {
        for (T item : items) {
            checkRemoving(item);
        }
        clear();
    }
    /** Sorts a copy before rebuilding the list to avoid transient duplicate items. */
    @Override
    public void sort(Comparator<? super T> comparator) {
        var sorted = new ArrayList<>(items);
        sorted.sort(comparator);
        clear();
        // A later change of the admission policy must not discard existing members.
        for (T item : sorted) {
            insertMember(size(), item);
        }
    }
}
