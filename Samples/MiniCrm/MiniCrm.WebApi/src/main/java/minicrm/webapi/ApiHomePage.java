/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package minicrm.webapi;

import java.sql.SQLException;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import tripous.samples.web.WebApiSetup;

/** Public introduction and host readiness for the remote clients. */
@RestController
final class ApiHomePage {
    private final WebApiSetup setup;

    //  ● Construction
    /** Keeps the shared setup service so the page reflects setup without a restart. */
    ApiHomePage(WebApiSetup setup) {
        this.setup = setup;
    }

    //  ● Public routes
    /** Reports web host availability independently of database setup. */
    @GetMapping("/health/ready")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void ready() {
    }
    /** Displays the service address without exposing local configuration. */
    @GetMapping(value = "/", produces = MediaType.TEXT_HTML_VALUE)
    String show(HttpServletRequest request) throws SQLException {
        return setup.show("MiniCrm", "Mini CRM", request.getRequestURL().toString());
    }
}
