/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.remoteops;

import tripous.UserContext;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Modifier;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Objects;
import java.util.TreeMap;
import java.util.regex.Pattern;

/** Process-wide registry and synchronous dispatcher for explicitly registered operations. */
public final class RemoteOperations {
    private static final Map<String, Class<? extends RemoteOperation>> items =
            new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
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
    /** Reads only the annotation declared by this class. */
    private static String declaredName(Class<? extends RemoteOperation> type) {
        var annotation = type.getDeclaredAnnotation(RemoteOperationName.class);
        if (annotation == null) {
            throw new IllegalArgumentException("The operation type must declare @RemoteOperationName.");
        }
        return annotation.value();
    }
    /** Checks the operation contract without constructing or executing application code. */
    private static void checkRegistration(String name, Class<? extends RemoteOperation> type) {
        if (name == null || name.isBlank()) {
            throw new IllegalArgumentException("An operation name is required.");
        }
        if (!RemoteOperation.class.isAssignableFrom(type) || Modifier.isAbstract(type.getModifiers())
                || type.getTypeParameters().length != 0) {
            throw new IllegalArgumentException("The type must be a concrete remote operation.");
        }
        try {
            if (!type.getConstructor().canAccess(null)) {
                throw new IllegalArgumentException("The operation constructor is inaccessible: " + type.getName());
            }
        } catch (NoSuchMethodException error) {
            throw new IllegalArgumentException("The operation type must have a public parameterless constructor.", error);
        }
    }
    /** Rejects a name already taken in either the registry or a pending batch. */
    private static IllegalStateException duplicate(String name) {
        return new IllegalStateException("Remote operation '" + name + "' is already registered.");
    }
    /** Propagates the constructor's own failure instead of an empty reflection message. */
    private static RemoteOperation create(Class<? extends RemoteOperation> type) throws Exception {
        try {
            return type.getConstructor().newInstance();
        } catch (InvocationTargetException error) {
            if (error.getCause() instanceof Exception cause) {
                throw cause;
            }
            if (error.getCause() instanceof Error cause) {
                throw cause;
            }
            throw error;
        }
    }

    //  ● Construction
    /** Prevents instantiation. */
    private RemoteOperations() {
    }

    //  ● Registration
    /** Registers an operation under its declared name. */
    public static void register(Class<? extends RemoteOperation> type) {
        register(declaredName(type), type);
    }
    /** Registers an explicit name or alias. The class need not declare an annotation. */
    public static void register(String name, Class<? extends RemoteOperation> type) {
        checkRegistration(name, type);
        synchronized (items) {
            if (items.putIfAbsent(name, type) != null) {
                throw duplicate(name);
            }
        }
    }
    /** Validates a batch before publishing any entry to concurrent readers or writers. */
    static void registerAll(List<Class<? extends RemoteOperation>> types) {
        var pending = new TreeMap<String, Class<? extends RemoteOperation>>(String.CASE_INSENSITIVE_ORDER);
        for (var type : types) {
            String name = declaredName(type);
            checkRegistration(name, type);
            if (pending.putIfAbsent(name, type) != null) {
                throw duplicate(name);
            }
        }
        synchronized (items) {
            for (String name : pending.keySet()) {
                if (items.containsKey(name)) {
                    throw duplicate(name);
                }
            }
            items.putAll(pending);
        }
    }

    //  ● Lookup
    /** Finds a registered type ignoring case, or returns null for an unknown name. */
    public static Class<? extends RemoteOperation> find(String name) {
        if (name == null || name.isBlank()) {
            return null;
        }
        synchronized (items) {
            return items.get(name);
        }
    }
    /** Returns the registered type or throws when the name is unknown. */
    public static Class<? extends RemoteOperation> get(String name) {
        var type = find(name);
        if (type == null) {
            throw new NoSuchElementException("Remote operation not found: " + name);
        }
        return type;
    }

    //  ● Execution
    /** Dispatches a request without a host context. */
    public static RemoteResponse execute(RemoteRequest request) {
        return execute(request, null);
    }
    /** Creates a fresh handler outside the registry lock and supplies the host context. */
    public static RemoteResponse execute(RemoteRequest request, UserContext context) {
        try {
            Objects.requireNonNull(request, "A remote request is required.");
            if (!isGuid(request.id())) {
                throw new IllegalArgumentException("The request ID must be a valid GUID.");
            }
            var operation = create(get(request.operationName()));
            operation.setUserContext(context);
            return Objects.requireNonNull(operation.execute(request), "The remote operation returned no response.");
        } catch (Exception error) {
            var response = new RemoteResponse();
            response.setIsSuccess(false);
            response.setErrorText(Objects.toString(error.getMessage(), error.getClass().getName()));
            return response;
        }
    }
}
