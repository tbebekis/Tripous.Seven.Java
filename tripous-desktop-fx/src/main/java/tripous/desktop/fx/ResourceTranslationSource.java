/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.desktop.fx;

import java.util.Objects;
import java.util.concurrent.CompletionStage;
import java.util.function.Function;
import java.util.function.Supplier;

import tripous.data.DataTable;

/**
 * Supplies asynchronous translation operations for a desktop session.
 * Each load transfers ownership of a fresh table to the form.
 * Save receives a language ID, resource key and translation. Delete removes a key in all languages.
 */
public record ResourceTranslationSource(Supplier<CompletionStage<DataTable>> load, ISave save,
                                        Function<String, CompletionStage<Void>> delete) {
    /** Saves one translation through the session's data source. */
    @FunctionalInterface
    public interface ISave {
        /** Stores the value or removes the translation when the value is blank. */
        CompletionStage<Void> save(String languageId, String key, String value);
    }

    //  ● Construction
    /** Requires all three operations before opening the form. */
    public ResourceTranslationSource {
        Objects.requireNonNull(load, "load");
        Objects.requireNonNull(save, "save");
        Objects.requireNonNull(delete, "delete");
    }
}
