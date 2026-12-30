/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.web;

import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.context.request.WebRequest;

/**
 * Supplies the application path to MVC templates. Import this advice in the host
 * so that links work both at the server root and under a servlet context.
 */
@ControllerAdvice
public final class WebViewAttributes {
    //  ● View data
    /** Returns the current request's context path, or an empty string at the root. */
    @ModelAttribute("contextPath")
    public String contextPath(WebRequest request) {
        return request.getContextPath();
    }
}
