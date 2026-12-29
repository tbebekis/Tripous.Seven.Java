/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package minierp.remapp.apphost;

import java.util.Map;
import java.util.TreeMap;

import tripous.ILocalizer;

/** Resolves the effective language dictionary of one signed-in API session. */
final class SessionLocalizer implements ILocalizer {
    private final Map<String, String> resources = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);

    //  ● Construction
    /** Validates the complete dictionary before it can replace the active localizer. */
    SessionLocalizer(Map<String, Object> response) {
        if (!(response.get("StringResources") instanceof Map<?, ?> values))
            throw new IllegalStateException("The API returned no string resources.");
        for (var entry : values.entrySet()) {
            if (!(entry.getKey() instanceof String key) || !(entry.getValue() instanceof String value)
                    || resources.putIfAbsent(key, value) != null)
                throw new IllegalStateException("Invalid string resource dictionary.");
        }
    }

    //  ● Lookup
    /** Uses the key when there is no translation. */
    @Override
    public String getText(String key) {
        return getText(key, null);
    }
    /** Resolves a key without changing the spelling of the fallback. */
    @Override
    public String getText(String key, String fallback) {
        return resources.getOrDefault(key, fallback == null ? key : fallback);
    }
    /** Explicit language requests cannot use the single effective session dictionary. */
    @Override
    public String getText(String languageId, String key, String fallback) {
        return fallback == null ? key : fallback;
    }
}
