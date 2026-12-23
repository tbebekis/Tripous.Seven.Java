/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.remoteops;

import tripous.Json;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/** Combines the overall operation status with named results. Use toJsonObject() for transport. */
public class RemoteResponse {
    private final Map<String, Object> results = new LinkedHashMap<>();
    private boolean isSuccess = true;
    private String errorText;

    //  ● Construction
    /** Creates a successful response without named results. */
    public RemoteResponse() {
    }

    //  ● Results
    /** Distinguishes an explicit null result from a missing result. */
    public boolean containsKey(String name) {
        return results.containsKey(Objects.requireNonNull(name, "name"));
    }
    /** Returns a named result or null when absent. Names are case-sensitive. */
    public Object findResult(String name) {
        return results.get(Objects.requireNonNull(name, "name"));
    }
    /** Adds or replaces a result. Status names are reserved regardless of case. */
    public void setResult(String name, Object value) {
        Objects.requireNonNull(name, "name");
        if ("IsSuccess".equalsIgnoreCase(name) || "ErrorText".equalsIgnoreCase(name)) {
            throw new IllegalArgumentException("The name is reserved for the response status.");
        }
        results.put(name, value);
    }
    /** Creates a detached JSON object with status and named results at the same level. */
    public Map<String, Object> toJsonObject() {
        Map<String, Object> packet = new LinkedHashMap<>();
        packet.put("IsSuccess", isSuccess);
        packet.put("ErrorText", errorText);
        results.forEach((name, value) -> packet.put(name, Json.deserialize(Json.serialize(value), Object.class)));
        return packet;
    }

    //  ● Properties
    /** Reports overall operation success. A failure can occur after a successful database commit. */
    public boolean isSuccess() {
        return isSuccess;
    }
    /** Sets the overall operation status. */
    public void setIsSuccess(boolean value) {
        isSuccess = value;
    }
    /** Returns the operation error message, if any. */
    public String errorText() {
        return errorText;
    }
    /** Sets the operation error message. */
    public void setErrorText(String value) {
        errorText = value;
    }
}
