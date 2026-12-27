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
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import tripous.Json;
import tripous.JsonOptions;

/** Publishes the startup contract for remote clients. */
@RestController
final class ApiEndpoints {
    private final AppDb database;

    //  ● Construction
    /** Uses the same account service as the host and setup filter. */
    ApiEndpoints(AppDb database) {
        this.database = database;
    }

    //  ● Startup
    /** Returns the next step and only exposes local setup options on direct loopback HTTPS. */
    @GetMapping(value = "/api/startup", produces = MediaType.APPLICATION_JSON_VALUE)
    ResponseEntity<String> startup(HttpServletRequest request) throws SQLException {
        // Until session authentication is available, no supplied token is valid.
        if (request.getHeader("Authorization") != null) {
            return ResponseEntity.status(401).build();
        }
        var state = AppHost.getStartupInfo(database.getAccounts(), null);
        var options = new JsonOptions();
        options.setFormatted(false);
        return ResponseEntity.ok(Json.serialize(database.getSetupInfo(state, request), options));
    }
}
