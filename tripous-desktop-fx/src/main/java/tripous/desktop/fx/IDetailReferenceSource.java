/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.desktop.fx;

import java.util.concurrent.CompletionStage;

import tripous.data.FieldDef;
import tripous.data.LocatorRequest;
import tripous.data.LocatorResult;
import tripous.data.LookupSource;

/** Optional capability of an item data source supplying field-specific reference data. */
public interface IDetailReferenceSource {
    /** Returns the already loaded choices for this field without waiting for a remote request. */
    LookupSource getLookup(FieldDef field);
    /** Reloads the choices and returns the updated lookup source for this field. */
    CompletionStage<LookupSource> reloadLookupAsync(FieldDef field);
    /**
     * Searches the field's locator. Send only request.context().parameters() as remote Parameters.
     * The caller closes the result after consuming its rows.
     */
    CompletionStage<LocatorResult> searchLocatorAsync(FieldDef field, LocatorRequest request);
}
