/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.remoteops;

import tripous.IJsonLoadable;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/** Identifies a remote operation and supplies its named parameters. */
public class RemoteRequest implements IJsonLoadable {
    private String id;
    private String operationName;
    private RemoteClientType clientType = RemoteClientType.Unknown;
    private Map<String, Object> params = new LinkedHashMap<>();
    private final Map<String, String> paddedJsonStrings = new LinkedHashMap<>();

    //  ● Construction
    /** Creates a request with an empty parameter map and no assigned request ID. */
    public RemoteRequest() {
    }

    //  ● JSON
    /** Tracks JSON strings whose whitespace the C# JsonElement path preserves. */
    @Override
    public void jsonLoaded() {
        paddedJsonStrings.clear();
        if (params != null) {
            params.forEach((name, value) -> {
                if (value instanceof String text && !text.equals(text.strip())) {
                    paddedJsonStrings.put(name, text);
                }
            });
        }
    }
    /** A replacement through the live map is a direct parameter, even when its text is equal. */
    boolean preservesWhitespace(String name, String text) {
        return paddedJsonStrings.get(name) == text;
    }

    //  ● Parameters
    /** Returns the named parameter or null when absent. Names are case-sensitive. */
    public Object findParam(String name) {
        return params == null ? null : params.get(Objects.requireNonNull(name, "name"));
    }
    /** Adds or replaces a parameter, recreating the map if it was explicitly cleared. */
    public void setParam(String name, Object value) {
        Objects.requireNonNull(name, "name");
        if (params == null) {
            params = new LinkedHashMap<>();
        }
        params.put(name, value);
        paddedJsonStrings.remove(name);
    }

    //  ● Properties
    /** Returns the client-generated request GUID, independent of any record ID in Params. */
    public String id() {
        return id;
    }
    /** Assigns the request GUID for validation by the dispatcher. */
    public void setId(String value) {
        id = value;
    }
    /** Returns the registered operation name. */
    public String operationName() {
        return operationName;
    }
    /** Selects the operation to execute. */
    public void setOperationName(String value) {
        operationName = value;
    }
    /** Returns the client type, initially Unknown. */
    public RemoteClientType clientType() {
        return clientType;
    }
    /** Sets the client type. Use Unknown for an unspecified client. */
    public void setClientType(RemoteClientType value) {
        clientType = Objects.requireNonNull(value, "clientType");
    }
    /** Returns the live parameter map or null if explicitly cleared. */
    public Map<String, Object> params() {
        return params;
    }
    /** Replaces the parameter map, allowing an explicit null. */
    public void setParams(Map<String, Object> value) {
        params = value;
        paddedJsonStrings.clear();
    }
}
