/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.remoteops;

import tripous.Json;
import tripous.UserContext;

import java.util.List;
import java.util.Map;

/** Handles one synchronous request with the identity supplied by its host. */
public abstract class RemoteOperation {
    private UserContext userContext;

    //  ● Construction
    /** Creates an operation before the dispatcher assigns its context. */
    protected RemoteOperation() {
    }

    //  ● Context
    /** Assigns the host context before execution. */
    final void setUserContext(UserContext value) {
        userContext = value;
    }
    /** Returns the context supplied by the host, or null for anonymous execution. */
    protected final UserContext userContext() {
        return userContext;
    }

    //  ● Execution
    /** Returns an empty string for a missing or null parameter and locale-independent text otherwise. */
    protected String getStringParam(RemoteRequest request, String name) {
        Object value = request == null ? null : request.findParam(name);
        return switch (value) {
            case null -> "";
            case String text -> request.preservesWhitespace(name, text) ? text : text.strip();
            case Boolean flag -> flag ? "True" : "False";
            case Map<?, ?> map -> Json.serialize(map);
            case List<?> list -> Json.serialize(list);
            default -> value.toString().strip();
        };
    }
    /** Executes the request. The dispatcher converts exceptions to failed responses. */
    public abstract RemoteResponse execute(RemoteRequest request) throws Exception;
}
