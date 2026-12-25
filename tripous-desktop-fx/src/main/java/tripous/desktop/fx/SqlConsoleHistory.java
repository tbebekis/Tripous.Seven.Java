/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.desktop.fx;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

import tripous.Strings;
import tripous.data.DbServerType;

/** Keeps the SQL editor history and its current position. */
public class SqlConsoleHistory {
    private final List<SqlConsoleHistoryItem> items = new ArrayList<>();
    private final List<Runnable> listeners = new ArrayList<>();
    private int index = -1;

    //  ● Navigation
    /** Notifies even at an endpoint so the editor can restore the stored text. */
    private void moveTo(int position) {
        if (!items.isEmpty()) {
            index = Math.clamp(position, 0, items.size() - 1);
            List.copyOf(listeners).forEach(Runnable::run);
        }
    }

    //  ● Construction
    /** Creates an empty history. */
    public SqlConsoleHistory() {
    }

    //  ● Operations
    /** Adds editor text using the default connection dialect. */
    public void add(String sqlText) {
        add(sqlText, DbServerType.Sqlite);
    }
    /** Suppresses only exact consecutive duplicates parsed for the same provider. */
    public void add(String sqlText, DbServerType serverType) {
        if (Strings.trim(sqlText).isEmpty()) {
            return;
        }
        if (items.isEmpty() || !items.getLast().sqlText().equals(sqlText)
                || items.getLast().serverType() != serverType) {
            items.add(new SqlConsoleHistoryItem(sqlText, serverType));
        }
        moveTo(items.size() - 1);
    }
    /** Restores the preceding entry, stopping at the first one. */
    public void prior() {
        moveTo(index - 1);
    }
    /** Restores the following entry, stopping at the last one. */
    public void next() {
        moveTo(index + 1);
    }

    //  ● Properties
    /** Returns the current entry or null when empty. */
    public SqlConsoleHistoryItem current() {
        return index < 0 ? null : items.get(index);
    }
    /** Reports whether there is no earlier entry. */
    public boolean bof() {
        return index <= 0;
    }
    /** Reports whether there is no later entry. */
    public boolean eof() {
        return index >= items.size() - 1;
    }
    /** Returns the unmodified editor text, or an empty string before the first entry. */
    public String currentSqlText() {
        return current() == null ? "" : current().sqlText();
    }

    //  ● Subscriptions
    /** Subscribes to editor text restoration. */
    public void addCurrentSqlTextChangedListener(Runnable listener) {
        listeners.add(Objects.requireNonNull(listener, "listener"));
    }
    /** Stops receiving editor text notifications. */
    public void removeCurrentSqlTextChangedListener(Runnable listener) {
        listeners.remove(listener);
    }
}
