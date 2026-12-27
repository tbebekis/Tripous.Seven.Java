/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.samples.web;

import java.sql.SQLException;
import java.util.function.Supplier;

import org.springframework.web.util.HtmlUtils;
import tripous.StartupInfo;
import tripous.StartupStep;
import tripous.data.AppUserAccounts;

/** Coordinates API availability and installation instructions for the sample hosts. */
public final class WebApiSetup {
    private final Supplier<AppUserAccounts> accounts;
    private volatile boolean ready;

    //  ● Construction
    /** Looks up the account service on demand because setup can complete after startup. */
    public WebApiSetup(Supplier<AppUserAccounts> accounts) {
        this.accounts = accounts;
    }

    //  ● Request routing
    /** Keeps startup available and stops querying the account count once installation completes. */
    public boolean isBlocked(String path) throws SQLException {
        if (ready || !(path.equals("/api") || path.startsWith("/api/"))
                || path.equals("/api/startup") || path.startsWith("/api/startup/")) {
            return false;
        }
        var service = accounts.get();
        if (service == null || !service.hasUsers()) {
            return true;
        }
        ready = true;
        return false;
    }

    //  ● Home page
    /** Shows the current step without exposing database paths or configuration values. */
    public String show(String name, String title, String address) throws SQLException {
        var service = accounts.get();
        var step = StartupInfo.resolve(service == null, service == null ? null : service.hasUsers(), false).step();
        String status;
        String instructions;
        String clients = HtmlUtils.htmlEscape(name) + ".RemApp or " + HtmlUtils.htmlEscape(name) + ".WebRemApp";
        if (step == StartupStep.RequiresConnectionSetup) {
            status = "Database setup required";
            instructions = "On the API host, open " + clients + " over local HTTPS and confirm the database connection.";
        } else if (step == StartupStep.RequiresFirstRun) {
            status = "Administrator setup required";
            instructions = "On the API host, open " + clients + " over local HTTPS and create the first administrator.";
        } else {
            status = "Ready";
            instructions = "Open " + clients + " and sign in using the API address below.";
        }
        boolean installed = step == StartupStep.RequiresLogin;
        String notice = installed ? "" : "<p>Complete setup and verify sign-in before making the service public. "
                + "Refresh this page to check the status.</p>";
        return """
                <!doctype html>
                <html lang="en">
                <head>
                  <meta charset="utf-8">
                  <meta name="viewport" content="width=device-width, initial-scale=1">
                  <title>%1$s Web API | %2$s</title>
                  <style>
                    body { margin: 0; padding: 8vh 1.25rem; background: #f0f4f7;
                           color: #233446; font: 1rem/1.6 system-ui, sans-serif; }
                    main { max-width: 39rem; margin-inline: auto; overflow-wrap: anywhere; }
                    h1 { font-size: 1.25rem; font-weight: 600; }
                    section { padding: clamp(1rem, 4vw, 2rem); background: white;
                              border: 1px solid #d5dfe6; border-top: 4px solid %3$s; border-radius: .5rem; }
                    h2 { margin: 0; color: %3$s; line-height: 1.3; }
                    code { font-size: .92em; background: #edf2f6; padding: .15em .3em; }
                    footer { border-top: 1px solid #d5dfe6; padding-top: 1rem; }
                  </style>
                </head>
                <body>
                  <main>
                    <h1>%1$s Web API</h1>
                    <section>
                      <h2>%2$s</h2>
                      <p>%4$s</p>
                      %5$s
                      <footer>API URL <code>%6$s</code></footer>
                    </section>
                  </main>
                </body>
                </html>
                """.formatted(HtmlUtils.htmlEscape(title), status, installed ? "#15634a" : "#915000",
                        instructions, notice, HtmlUtils.htmlEscape(address));
    }
}
