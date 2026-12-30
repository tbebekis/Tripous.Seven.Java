/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.web;

import java.util.Map;

/** Renders a named partial view without writing to the HTTP response. */
@FunctionalInterface
public interface IViewToStringConverter {
    //  ● Views
    /** Renders a model without extra view data. */
    default String viewToString(String viewName, Object model) {
        return viewToString(viewName, model, null);
    }
    /** Renders a model with optional named template parameters. */
    String viewToString(String viewName, Object model, Map<String, Object> additionalViewData);
}
