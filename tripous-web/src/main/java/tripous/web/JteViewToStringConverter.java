/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.web;

import java.util.HashMap;
import java.util.Map;
import java.util.Objects;

import gg.jte.TemplateEngine;
import gg.jte.TemplateNotFoundException;
import gg.jte.output.StringOutput;
import org.springframework.context.annotation.Primary;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

/** Renders HTML fragments with the host's JTE engine and request context. */
@Primary
public final class JteViewToStringConverter implements IViewToStringConverter {
    private final TemplateEngine engine;

    //  ● Construction
    /** Shares the template engine used by the MVC host. */
    public JteViewToStringConverter(TemplateEngine engine) {
        this.engine = Objects.requireNonNull(engine);
    }

    //  ● Views
    /** Accepts a logical view name or a .jte path relative to the template root. */
    @Override
    public String viewToString(String viewName, Object model, Map<String, Object> additionalViewData) {
        if (viewName == null || viewName.isBlank()) {
            throw new IllegalArgumentException("A view name is required.");
        }
        String path = viewName.endsWith(".jte") ? viewName : viewName + ".jte";
        var parameters = new HashMap<String, Object>();
        if (additionalViewData != null) {
            parameters.putAll(additionalViewData);
        }
        parameters.put("model", model);
        parameters.put("contextPath", RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes
                ? ServletUriComponentsBuilder.fromCurrentContextPath().build().getPath() : "");
        var output = new StringOutput();
        try {
            engine.render(path, parameters, output);
        } catch (TemplateNotFoundException ex) {
            throw new IllegalStateException("View not found: " + viewName, ex);
        }
        return output.toString();
    }
}
