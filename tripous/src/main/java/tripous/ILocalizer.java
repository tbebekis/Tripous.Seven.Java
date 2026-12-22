/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous;

/** Resolves stable resource keys to display text. */
public interface ILocalizer {
    //  ● Lookup
    /** Looks up a key in the current UI language. */
    String getText(String key);
    /** Looks up a key in the current UI language with a fallback. */
    String getText(String key, String fallback);
    /** Looks up a key by language identifier with a fallback. */
    String getText(String languageId, String key, String fallback);
}
