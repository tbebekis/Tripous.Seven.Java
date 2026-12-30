/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.webdesk;

import tripous.remoteops.RemoteRequest;
import tripous.remoteops.RemoteResponse;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Modifier;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.concurrent.Callable;
import java.util.function.Function;

/** An application's explicit, case-insensitive WebDesk operation registry. */
public final class AjaxOperations {
    private final Map<String, Callable<AjaxOperation>> operations = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
    private final Function<Class<? extends AjaxOperation>, AjaxOperation> factory;

    //  ● Activation
    /** Resolves the constructor at registration and delays instance creation until dispatch. */
    private Callable<AjaxOperation> activator(Class<? extends AjaxOperation> type) {
        if (factory != null) {
            return () -> type.cast(Objects.requireNonNull(factory.apply(type), "Missing operation: " + type.getName()));
        }
        try {
            var constructor = type.getConstructor();
            if (!constructor.canAccess(null)) {
                throw new IllegalArgumentException("Inaccessible Ajax operation: " + type.getName());
            }
            return constructor::newInstance;
        } catch (NoSuchMethodException ex) {
            throw new IllegalArgumentException("Supply an operation factory for " + type.getName(), ex);
        }
    }

    //  ● Construction
    /** Creates a registry for operations with accessible public no-argument constructors. */
    public AjaxOperations() {
        factory = null;
    }
    /** Uses a host factory that constructs a new operation with its dependencies on every call. */
    public AjaxOperations(Function<Class<? extends AjaxOperation>, AjaxOperation> factory) {
        this.factory = Objects.requireNonNull(factory, "factory");
    }

    //  ● Registration
    /** Registers all names declared directly on the class, rejecting the entire set on any conflict. */
    public synchronized void register(Class<? extends AjaxOperation> type) {
        Objects.requireNonNull(type, "type");
        if (!AjaxOperation.class.isAssignableFrom(type) || Modifier.isAbstract(type.getModifiers())
                || type.getTypeParameters().length != 0) {
            throw new IllegalArgumentException("Expected a concrete Ajax operation: " + type.getName());
        }
        var names = new TreeSet<String>(String.CASE_INSENSITIVE_ORDER);
        for (var attribute : type.getDeclaredAnnotationsByType(AjaxOperationAttribute.class)) {
            String name = attribute.value();
            if (name.isBlank()) {
                throw new IllegalArgumentException("An Ajax operation name is required.");
            }
            if (!names.add(name) || operations.containsKey(name)) {
                throw new IllegalStateException("Ajax operation '" + name + "' is already registered.");
            }
        }
        if (names.isEmpty()) {
            throw new IllegalArgumentException("The operation must declare @AjaxOperationAttribute.");
        }
        var create = activator(type);
        names.forEach(name -> operations.put(name, create));
    }

    //  ● Execution
    /** Returns null for an unknown name. Construction and execution run outside the registry lock. */
    public RemoteResponse execute(RemoteRequest request, AjaxOperationContext context) throws Exception {
        Objects.requireNonNull(context, "context");
        String name = request.operationName();
        Callable<AjaxOperation> create;
        synchronized (this) {
            create = name == null ? null : operations.get(name);
        }
        if (create == null) {
            return null;
        }
        AjaxOperation operation;
        try {
            operation = create.call();
        } catch (InvocationTargetException ex) {
            if (ex.getCause() instanceof Exception cause) {
                throw cause;
            }
            if (ex.getCause() instanceof Error cause) {
                throw cause;
            }
            throw ex;
        }
        return operation.execute(request, context);
    }
}
