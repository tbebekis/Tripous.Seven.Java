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
import org.springframework.web.util.HtmlUtils;

/** Public introduction and host readiness for the remote clients. */
@RestController
final class ApiHomePage {
    private final AppDb database;

    //  ● Construction
    /** Keeps the shared database so the page reflects setup without a restart. */
    ApiHomePage(AppDb database) {
        this.database = database;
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
        var accounts = database.getAccounts();
        String status = accounts != null && accounts.hasUsers() ? "Ready" : "Setup required";
        return """
                <!doctype html>
                <html lang="en">
                <head>
                  <meta charset="utf-8">
                  <meta name="viewport" content="width=device-width, initial-scale=1">
                  <title>Mini CRM Web API</title>
                  <style>
                    body { margin: 0; padding: 3rem 1.5rem; background: #eceff1;
                           color: #20262c; font: 1rem/1.6 system-ui, sans-serif; }
                    main { max-width: 34rem; margin-inline: auto; }
                    h1 { margin: 0 0 .75rem; }
                    dl { padding: 1rem 1.25rem; border: 1px solid #c8c8c8;
                         border-radius: .25rem; background: white; }
                    dt { font-weight: 600; }
                    dd { margin: 0 0 .75rem; overflow-wrap: anywhere; }
                    dd:last-child { margin-bottom: 0; }
                  </style>
                </head>
                <body>
                  <main>
                    <h1>Mini CRM Web API</h1>
                    <p>This service handles sign-in and data operations for the MiniCrm remote clients.</p>
                    <p>To work with customers, contacts and activities, open MiniCrm.RemApp or MiniCrm.WebRemApp.</p>
                    <dl>
                      <dt>API URL</dt>
                      <dd><code>%s</code></dd>
                      <dt>Status</dt>
                      <dd>%s</dd>
                    </dl>
                  </main>
                </body>
                </html>
                """.formatted(HtmlUtils.htmlEscape(request.getRequestURL().toString()), status);
    }
}
