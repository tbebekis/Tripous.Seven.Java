/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous;

import java.util.LinkedHashSet;
import java.util.Set;

/** Mutable per-operation options. Shared defaults are installed and retrieved by copy. */
public final class JsonOptions {
    private boolean camelCase = false;
    private boolean formatted = true;
    private boolean caseInsensitiveProperties = true;
    private boolean ignoreNullValues = true;
    private boolean allowComments = true;
    private boolean allowTrailingCommas = true;
    private boolean allowReadingNumbersFromStrings = true;
    private int decimals;
    private final Set<String> excludeProperties = new LinkedHashSet<>();

    //  ● Construction
    /** Creates the standard Tripous JSON conventions. */
    public JsonOptions() {
    }
    /** Copies all settings including the excluded names. */
    public JsonOptions(JsonOptions source) {
        camelCase = source.camelCase;
        formatted = source.formatted;
        caseInsensitiveProperties = source.caseInsensitiveProperties;
        ignoreNullValues = source.ignoreNullValues;
        allowComments = source.allowComments;
        allowTrailingCommas = source.allowTrailingCommas;
        allowReadingNumbersFromStrings = source.allowReadingNumbersFromStrings;
        decimals = source.decimals;
        excludeProperties.addAll(source.excludeProperties);
    }

    //  ● Options
    /** Returns whether to use camelCase for conventional names and enum labels. */
    public boolean camelCase() {
        return camelCase;
    }
    /** Sets whether to use camelCase for conventional names and enum labels. */
    public void setCamelCase(boolean value) {
        camelCase = value;
    }
    /** Returns whether to indent JSON output. */
    public boolean formatted() {
        return formatted;
    }
    /** Sets whether to indent JSON output. */
    public void setFormatted(boolean value) {
        formatted = value;
    }
    /** Returns whether to match property names independently of case. */
    public boolean caseInsensitiveProperties() {
        return caseInsensitiveProperties;
    }
    /** Sets whether to match property names independently of case. */
    public void setCaseInsensitiveProperties(boolean value) {
        caseInsensitiveProperties = value;
    }
    /** Returns whether to omit null properties on output. */
    public boolean ignoreNullValues() {
        return ignoreNullValues;
    }
    /** Sets whether to omit null properties on output. */
    public void setIgnoreNullValues(boolean value) {
        ignoreNullValues = value;
    }
    /** Returns whether to accept Java-style comments. */
    public boolean allowComments() {
        return allowComments;
    }
    /** Sets whether to accept Java-style comments. */
    public void setAllowComments(boolean value) {
        allowComments = value;
    }
    /** Returns whether to accept trailing commas. */
    public boolean allowTrailingCommas() {
        return allowTrailingCommas;
    }
    /** Sets whether to accept trailing commas. */
    public void setAllowTrailingCommas(boolean value) {
        allowTrailingCommas = value;
    }
    /** Returns whether to accept quoted numbers. */
    public boolean allowReadingNumbersFromStrings() {
        return allowReadingNumbersFromStrings;
    }
    /** Sets whether to accept quoted numbers. */
    public void setAllowReadingNumbersFromStrings(boolean value) {
        allowReadingNumbersFromStrings = value;
    }
    /** Returns the number of fractional digits, or zero to preserve precision. */
    public int decimals() {
        return decimals;
    }
    /** Sets fixed fractional digits for BigDecimal and double output only. */
    public void setDecimals(int value) {
        if (value < 0 || value > 99) {
            throw new IllegalArgumentException("Expected 0 to 99 decimal places.");
        }
        decimals = value;
    }
    /** Returns the live set of exact JSON property names to omit on input and output. */
    public Set<String> excludeProperties() {
        return excludeProperties;
    }
}
