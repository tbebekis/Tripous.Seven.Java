/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.desktop.fx;

import java.sql.SQLException;
import java.text.Collator;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

import tripous.data.DataColumn;
import tripous.data.DataRow;
import tripous.data.FieldDef;
import tripous.data.LookupItem;
import tripous.data.LookupSource;
import tripous.data.TableDef;

/** Resolves a lookup column once and keeps database work out of cell rendering and sorting. */
final class GridLookup {
    private final DataColumn<?> col;
    private final TableDef table;
    private final String alias;
    private final Map<Object, LookupItem> choices = new HashMap<>();
    private List<LookupItem> items;
    private LookupSource source;
    private final boolean nullable;

    //  ● Construction
    /** Validates every key before installing the column and excludes forbidden empty choices. */
    GridLookup(DataColumn<?> col, FieldDef field, LookupSource source) {
        this.col = col;
        table = field == null ? null : field.tableDef();
        alias = LookupValues.snapshotAlias(field, source);
        nullable = FieldBinding.allowsNull(col, field);
        refresh(source);
    }

    //  ● Source
    /** Returns the shared lookup for this grid. */
    LookupSource source() {
        return source;
    }
    /** Replaces the cached choices only after checking every incoming key. */
    void refresh(LookupSource source) {
        var replacements = new HashMap<Object, LookupItem>();
        var available = new ArrayList<LookupItem>();
        try {
            for (var item : source.getList()) {
                Object value = key(item);
                if (value != null || nullable) {
                    replacements.putIfAbsent(value, item);
                    available.add(item);
                }
            }
        } catch (SQLException exception) {
            throw new IllegalStateException("Cannot load lookup " + source.lookupDef().name(), exception);
        } catch (ArithmeticException | IllegalArgumentException exception) {
            throw new IllegalArgumentException("Invalid lookup key for " + col.name(), exception);
        }
        this.source = source;
        choices.clear();
        choices.putAll(replacements);
        items = List.copyOf(available);
    }

    //  ● Choices
    /** Returns the choices in source order. */
    List<LookupItem> items() {
        return items;
    }
    /** Returns the first matching item or null for a missing key. */
    LookupItem findItem(Object value) {
        return choices.get(value);
    }
    /** Converts an item to the actual storage type of the edited column. */
    Object key(LookupItem item) {
        return item == null || item.isNullItem() ? null : LookupValues.key(col.type(), item.value());
    }
    /** Displays an unknown key as text without changing its stored value. */
    String label(Object value) {
        var item = findItem(value);
        return item == null ? Objects.toString(value, "") : item.toString();
    }
    /** Sorts by localized labels without retaining the source rows in the view comparator. */
    Comparator<Object> comparator(Locale locale) {
        var labels = new HashMap<Object, String>();
        choices.forEach((value, item) -> labels.put(value, item.toString()));
        return Comparator.comparing(value -> labels.getOrDefault(value, Objects.toString(value, "")),
                Collator.getInstance(locale));
    }
    /** Posts only a changed selection, even if the key update moves the row in a sorted view. */
    void post(DataRow row, Object value) {
        if (Objects.equals(row.get(col), value) || value == null && !nullable) {
            return;
        }
        var item = findItem(value);
        row.set(col.name(), value);
        if (table != null && LookupValues.retainsKey(row, col, value)) {
            table.assignLookupSnapshots(row, alias, value == null || item == null ? null : item.row());
        }
    }
}
