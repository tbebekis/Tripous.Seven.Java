/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.webdesk;

import tripous.Json;
import tripous.JsonOptions;
import tripous.UserContext;
import tripous.remoteops.RemoteClientType;
import tripous.remoteops.RemoteRequest;
import tripous.remoteops.RemoteResponse;
import tripous.web.IViewToStringConverter;
import tripous.web.WebController;

import java.util.LinkedHashMap;
import java.util.Objects;
import java.util.UUID;
import java.util.regex.Pattern;

import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;

/** Shared Ajax endpoint. The host must enforce authentication and CSRF before dispatch. */
public abstract class WebDeskAjaxController extends WebController {
    private final AjaxOperations operations;
    private static final String dashed = "[0-9a-f]{8}(?:-[0-9a-f]{4}){3}-[0-9a-f]{12}";
    private static final Pattern guid = Pattern.compile("[0-9a-f]{32}|" + dashed
            + "|\\{" + dashed + "\\}|\\(" + dashed + "\\)", Pattern.CASE_INSENSITIVE);
    private static final Pattern hexGuid = Pattern.compile(
            "\\{0x[0-9a-f]{1,8},(?:0x[0-9a-f]{1,4},){2}\\{(?:0x[0-9a-f]{1,2},){7}0x[0-9a-f]{1,2}\\}\\}",
            Pattern.CASE_INSENSITIVE);

    //  ● Validation
    /** Accepts the five standard .NET GUID representations without normalizing the request ID. */
    private static boolean isGuid(String id) {
        if (id == null) {
            return false;
        }
        String text = id.strip();
        return guid.matcher(text).matches()
                || (text.startsWith("{") && hexGuid.matcher(text.replaceAll("\\s+", "")).matches());
    }

    //  ● Responses
    /** Prevents caching of both successful responses and rejected requests. */
    private static ResponseEntity.BodyBuilder response(int status) {
        return ResponseEntity.status(status).cacheControl(CacheControl.noStore());
    }
    /** Emits only the generic error message for a failed operation. */
    private static String envelope(RemoteResponse result) {
        var data = new LinkedHashMap<String, Object>();
        data.put("IsSuccess", result.isSuccess());
        if (result.isSuccess()) {
            data.put("Packet", result.toJsonObject());
        } else {
            data.put("ErrorText", "The data operation could not be completed.");
        }
        var options = new JsonOptions();
        options.setFormatted(false);
        return Json.serialize(data, options);
    }

    //  ● Construction
    /** Receives the application's renderer and operation registry. */
    protected WebDeskAjaxController(IViewToStringConverter converter, AjaxOperations operations) {
        super(converter);
        this.operations = Objects.requireNonNull(operations, "operations");
    }

    //  ● Dispatch
    /** Resolves the current user's context from the host session. */
    protected abstract UserContext getUserContext();
    /** Validates the browser request and dispatches it with the server's identity and client type. */
    @PostMapping(path = "/Ajax/Execute", consumes = MediaType.APPLICATION_JSON_VALUE, produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<String> execute(@RequestBody(required = false) String body) throws Exception {
        if (body == null || body.isBlank()) {
            return response(400).build();
        }
        RemoteRequest request;
        try {
            request = Json.deserialize(body, RemoteRequest.class);
        } catch (RuntimeException failure) {
            if (Json.isJsonException(failure)) {
                return response(400).build();
            }
            throw failure;
        }
        if (request == null || request.operationName() == null || request.operationName().isBlank()) {
            return response(400).build();
        }
        var user = getUserContext();
        if (user == null || user.currentUser() == null) {
            return response(403).build();
        }
        if (!isGuid(request.id())) {
            request.setId(UUID.randomUUID().toString());
        }
        request.setClientType(RemoteClientType.Web);
        RemoteResponse result;
        try {
            result = operations.execute(request, new AjaxOperationContext(this, user));
        } catch (SecurityException denied) {
            return response(403).build();
        }
        if (result == null) {
            return response(404).build();
        }
        return response(200).contentType(MediaType.APPLICATION_JSON).body(envelope(result));
    }
}
