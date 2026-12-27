/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package minicrm.webapi;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Map;
import java.util.TreeMap;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import tripous.Json;
import tripous.JsonOptions;
import tripous.UserContext;
import tripous.data.Db;
import tripous.data.DbServerType;
import tripous.data.SqlStore;
import tripous.remoteops.RemoteOperations;
import tripous.remoteops.RemoteRequest;
import tripous.remoteops.RemoteResponse;
import tripous.samples.web.ApiSessions;
import tripous.samples.web.TokenResponse;

/** Publishes the Mini CRM setup, authentication and remote operation contracts. */
@RestController
@RequestMapping("/api")
final class ApiEndpoints {
    private final AppDb database;
    private final ObjectProvider<ApiSessions> sessions;
    private final JsonOptions json = new JsonOptions();

    /** Reads flat request fields without coercing numbers or booleans to credential strings. */
    private record RequestFields(Map<String, Object> values) {
        //  ● Values
        /** Allows omitted or null fields, leaving required-field checks to each route. */
        String text(String name) {
            Object value = values.get(name);
            if (value == null || value instanceof String)
                return (String) value;
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        }
        /** Accepts a provider name or its stable integer identifier. */
        DbServerType serverType() {
            Object value = values.get("ServerType");
            if (value == null)
                return null;
            for (var type : DbServerType.values()) {
                if ((value instanceof String name && type.name().equalsIgnoreCase(name))
                        || Integer.valueOf(type.value()).equals(value))
                    return type;
            }
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        }
        /** Omits all input fields from diagnostics. */
        @Override
        public String toString() {
            return "RequestFields";
        }
    }

    /** Optional connection selection for the local installer. */
    private record DatabaseSetupRequest(DbServerType serverType, String connectionString) {
        //  ● Diagnostics
        /** Omits connection credentials from diagnostics. */
        @Override
        public String toString() {
            return "DatabaseSetupRequest";
        }
    }

    /** Credentials for the first administrator. */
    private record FirstAccountRequest(String userName, String fullName, String password) {
        //  ● Diagnostics
        /** Omits credentials from diagnostics. */
        @Override
        public String toString() {
            return "FirstAccountRequest";
        }
    }

    /** Credentials and optional session language. */
    private record LoginRequest(String userName, String password, String cultureCode) {
        //  ● Diagnostics
        /** Omits credentials from diagnostics. */
        @Override
        public String toString() {
            return "LoginRequest";
        }
    }

    /** One refresh credential. */
    private record RefreshRequest(String refreshToken) {
        //  ● Diagnostics
        /** Omits credentials from diagnostics. */
        @Override
        public String toString() {
            return "RefreshRequest";
        }
    }

    //  ● HTTP contracts
    /** Decodes UTF-8 with the Tripous naming rules. Invalid bodies never reach the services. */
    private <T> T read(byte[] body, Class<T> type) {
        try {
            String text = StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(body)).toString();
            return Json.deserialize(text, type, json);
        } catch (CharacterCodingException failure) {
            return null;
        } catch (RuntimeException failure) {
            if (Json.isJsonException(failure))
                return null;
            throw failure;
        }
    }
    /** Reads a case-insensitive JSON object for setup and authentication. */
    private RequestFields fields(byte[] body) {
        if (!(read(body, Object.class) instanceof Map<?, ?> input))
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        var values = new TreeMap<String, Object>(String.CASE_INSENSITIVE_ORDER);
        input.forEach((key, value) -> values.put((String) key, value));
        return new RequestFields(values);
    }
    /** Serializes a successful response without Spring property renaming. */
    private ResponseEntity<String> ok(Object value) {
        return ResponseEntity.ok().contentType(MediaType.APPLICATION_JSON).body(Json.serialize(value, json));
    }
    /** Returns the same status for rejected login and refresh credentials. */
    private ResponseEntity<String> tokens(TokenResponse response) {
        return response == null ? ResponseEntity.status(401).build() : ok(response);
    }
    /** Requires a single Bearer header and never accepts credentials from the URL. */
    private ApiSessions.AuthenticationResult authenticate(HttpServletRequest request) throws SQLException {
        var headers = request.getHeaders("Authorization");
        if (!headers.hasMoreElements() || database.getAccounts() == null)
            return null;
        String header = headers.nextElement();
        if (headers.hasMoreElements() || !header.regionMatches(true, 0, "Bearer ", 0, 7))
            return null;
        return sessions.getObject().authenticate(header.substring(7));
    }
    /** Includes only this operation's statement text when an administrator explicitly requests it. */
    private RemoteResponse executeOperation(RemoteRequest request, UserContext context) {
        var user = context.currentUser();
        if (!Db.settings().logSqlStatements() || !(user.isAdmin() || user.isGod())
                || !Boolean.TRUE.equals(request.findParam("IncludeSqlLog")))
            return RemoteOperations.execute(request, context);

        var statements = new ArrayList<String>();
        int[] remaining = {64_000};
        var response = SqlStore.captureSqlStatements(() -> RemoteOperations.execute(request, context), sql -> {
            if (sql.length() <= remaining[0]) {
                statements.add(sql);
                remaining[0] -= sql.length();
            }
        });
        if (!statements.isEmpty())
            response.setResult("SqlStatements", statements);
        return response;
    }

    //  ● Construction
    /** Keeps session resolution lazy while the host is awaiting local installation. */
    ApiEndpoints(AppDb database, ObjectProvider<ApiSessions> sessions) {
        this.database = database;
        this.sessions = sessions;
        json.setFormatted(false);
        json.setAllowComments(false);
        json.setAllowTrailingCommas(false);
    }

    //  ● Startup
    /** Accepts anonymous startup and requires a valid session when credentials are supplied. */
    @GetMapping("/startup")
    ResponseEntity<String> startup(HttpServletRequest request) throws SQLException {
        UserContext context = null;
        if (request.getHeader("Authorization") != null) {
            var result = authenticate(request);
            if (result == null)
                return ResponseEntity.status(401).build();
            context = result.userContext();
        }
        var state = AppHost.getStartupInfo(database.getAccounts(), context);
        return ok(database.getSetupInfo(state, request));
    }
    /** Prepares the local operator's selected or preconfigured database. */
    @PostMapping(value = "/startup/database", consumes = MediaType.APPLICATION_JSON_VALUE)
    ResponseEntity<String> setUpDatabase(HttpServletRequest request, @RequestBody byte[] body) {
        if (!database.canRunSetup(request))
            return ResponseEntity.status(403).build();
        var fields = fields(body);
        var input = new DatabaseSetupRequest(fields.serverType(), fields.text("ConnectionString"));
        try {
            database.createDatabase(input.serverType(), input.connectionString());
            return ResponseEntity.noContent().build();
        } catch (IOException | SQLException | RuntimeException failure) {
            return ResponseEntity.badRequest().build();
        }
    }
    /** Creates the first God account locally and signs in that account. */
    @PostMapping(value = "/startup/first-account", consumes = MediaType.APPLICATION_JSON_VALUE)
    ResponseEntity<String> createFirstAccount(HttpServletRequest request, @RequestBody byte[] body)
            throws SQLException, GeneralSecurityException {
        if (!database.canRunSetup(request))
            return ResponseEntity.status(403).build();
        var fields = fields(body);
        var input = new FirstAccountRequest(fields.text("UserName"), fields.text("FullName"), fields.text("Password"));
        if (input.userName() == null || input.userName().isBlank() || input.userName().strip().length() > 64
                || input.fullName() == null || input.fullName().isBlank() || input.fullName().strip().length() > 96
                || input.password() == null || input.password().isBlank())
            return ResponseEntity.badRequest().build();
        var user = database.createFirstAccount(input.userName(), input.fullName(), input.password());
        if (user == null)
            return ResponseEntity.status(409).build();
        return ok(sessions.getObject().createSession(user));
    }

    //  ● Authentication
    /** Lists enabled login cultures in application order. */
    @GetMapping("/login/cultures")
    ResponseEntity<String> cultures() throws SQLException {
        return ok(AppDb.loadLoginCultures());
    }
    /** Validates the requested language before entering the login transaction. */
    @PostMapping(value = "/login", consumes = MediaType.APPLICATION_JSON_VALUE)
    ResponseEntity<String> login(@RequestBody byte[] body) throws SQLException, GeneralSecurityException {
        var fields = fields(body);
        var input = new LoginRequest(fields.text("UserName"), fields.text("Password"), fields.text("CultureCode"));
        String culture = null;
        if (input.cultureCode() != null && !input.cultureCode().isBlank()) {
            culture = Arrays.stream(AppDb.loadLoginCultures()).filter(input.cultureCode()::equalsIgnoreCase)
                    .findFirst().orElse(null);
            if (culture == null)
                return ResponseEntity.badRequest().build();
        }
        return tokens(sessions.getObject().login(database.getAccounts(), input.userName(), input.password(), culture));
    }
    /** Rotates a session's refresh credential. */
    @PostMapping(value = "/refresh", consumes = MediaType.APPLICATION_JSON_VALUE)
    ResponseEntity<String> refresh(@RequestBody byte[] body) throws SQLException, GeneralSecurityException {
        var input = new RefreshRequest(fields(body).text("RefreshToken"));
        return tokens(sessions.getObject().refresh(input.refreshToken()));
    }
    /** Revokes the authenticated session. */
    @PostMapping("/logout")
    ResponseEntity<String> logout(HttpServletRequest request) throws SQLException {
        var result = authenticate(request);
        if (result == null)
            return ResponseEntity.status(401).build();
        sessions.getObject().revoke(result.token());
        return ResponseEntity.noContent().build();
    }

    //  ● Remote operations
    /** Supplies only the server-authenticated identity to the dispatcher. */
    @PostMapping(value = "/operations", consumes = MediaType.APPLICATION_JSON_VALUE)
    ResponseEntity<String> operations(HttpServletRequest request, @RequestBody byte[] body) throws SQLException {
        var result = authenticate(request);
        if (result == null)
            return ResponseEntity.status(401).build();
        var input = read(body, RemoteRequest.class);
        if (input == null)
            return ResponseEntity.badRequest().build();
        return ok(executeOperation(input, result.userContext()).toJsonObject());
    }
}
