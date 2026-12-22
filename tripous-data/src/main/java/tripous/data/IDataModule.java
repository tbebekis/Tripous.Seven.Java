/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.data;

import java.sql.SQLException;
import java.util.NoSuchElementException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;

/**
 * Supplies a form with working tables and operations backed by a local or remote data source.
 * Operations may complete on the calling thread. Asynchronous failures are reported through
 * the returned stage.
 */
public interface IDataModule {
    //  ● Working tables
    /** Returns the table bound to the list grid. */
    MemTable listTable();
    /** Returns the root of the editable item tree. */
    MemTable itemTable();
    /** Finds the root or a nested detail by name ignoring case, or throws if absent. */
    default MemTable getTable(String tableName) {
        for (var tbl : itemTable().getTreeAsFlatList()) {
            if (tbl.name().equalsIgnoreCase(tableName)) {
                return tbl;
            }
        }
        throw new NoSuchElementException("Table not found: " + tableName);
    }
    /** Returns the key from the last successful commit. */
    Object lastCommittedId();

    //  ● List operations
    /** Resolves the selected list's filters, which may require database metadata. */
    SqlFilterDefs getListFilterDefinitions(SelectDef select) throws SQLException;
    /** Loads the selected list and returns its row count. */
    CompletionStage<Integer> listSelectAsync(SelectDef select, SqlFilterDefs filters);

    //  ● Item operations
    /** Prepares a new item for editing. */
    CompletionStage<Void> insertAsync();
    /** Adds a detail row with the defaults for the current item. */
    CompletionStage<DataRow> addDetailAsync(MemTable tbl);
    /** Deletes the item identified by the given key. */
    CompletionStage<Void> deleteAsync(Object rowId);
    /** Deletes only a matching version. Sources without this capability must fail the request. */
    default CompletionStage<Void> deleteAsync(Object rowId, String expectedRowVersion) {
        return CompletableFuture.failedFuture(
                new UnsupportedOperationException("This data source does not support versioned deletes."));
    }
    /** Loads the item identified by the given key for editing. */
    CompletionStage<Void> editAsync(Object rowId);
    /** Saves the current item and its detail changes. */
    CompletionStage<Void> commitAsync();
    /** Returns whether the item has pending changes. */
    boolean hasChanges();
    /** Rejects pending edits. */
    void cancel();
}
