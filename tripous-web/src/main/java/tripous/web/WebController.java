/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.web;

import java.util.Map;
import java.util.Objects;

/** Base for MVC controllers that supply rendered HTML to Tripous operations. */
public abstract class WebController implements IViewToStringConverter {
    private final IViewToStringConverter converter;

    //  ● Construction
    /** Uses the host's view renderer for all partial views. */
    protected WebController(IViewToStringConverter converter) {
        this.converter = Objects.requireNonNull(converter);
    }

    //  ● Views
    /** Renders a fragment with the supplied model and optional view data. */
    @Override
    public String viewToString(String viewName, Object model, Map<String, Object> additionalViewData) {
        return converter.viewToString(viewName, model, additionalViewData);
    }
}
