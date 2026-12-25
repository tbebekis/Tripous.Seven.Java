/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous;

import tripous.internal.json.JsonEngine;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Objects;

/** Tripous JSON conversion and UTF-8 file operations. */
public final class Json {
    private static volatile JsonEngine defaults = new JsonEngine(new JsonOptions());

    //  ● Private methods
    /** Reuses the shared engine unless custom options were supplied. */
    private static JsonEngine engine(JsonOptions options) {
        return options == null ? defaults : new JsonEngine(options);
    }
    /** Notifies only the successfully loaded root. */
    private static void notifyJsonLoaded(Object root) {
        if (root instanceof IJsonLoadable loadable) {
            loadable.jsonLoaded();
        }
    }

    //  ● Construction
    /** Prevents construction of this utility class. */
    private Json() {
    }

    //  ● Options
    /** Returns an independent copy of the active defaults. */
    public static JsonOptions defaultOptions() {
        return defaults.options();
    }
    /** Installs a snapshot for subsequent operations. */
    public static void setDefaultOptions(JsonOptions options) {
        defaults = new JsonEngine(Objects.requireNonNull(options, "options"));
    }

    //  ● Conversion
    /** Tests the supplied exception itself for a JSON processing failure. Returns false for null. */
    public static boolean isJsonException(Throwable failure) {
        return JsonEngine.isJsonException(failure);
    }
    /** Serializes a value with shared defaults. */
    public static String serialize(Object instance) {
        return serialize(instance, null);
    }
    /** Serializes a value with optional per-call settings. */
    public static String serialize(Object instance, JsonOptions options) {
        return engine(options).serialize(instance);
    }
    /** Creates a root object using shared defaults. */
    public static <T> T deserialize(String text, Class<T> type) {
        return deserialize(text, type, null);
    }
    /** Creates a root object and notifies it once after successful conversion. */
    public static <T> T deserialize(String text, Class<T> type, JsonOptions options) {
        T result = engine(options).deserialize(text, type);
        notifyJsonLoaded(result);
        return result;
    }
    /** Populates an existing root using shared defaults. */
    public static void populateObject(Object instance, String text) {
        populateObject(instance, text, null);
    }
    /**
     * Resets absent properties to type defaults and refills getter-only mutable collections.
     * Conversion precedes mutation. Setter and collection failures do not roll back earlier writes.
     */
    public static void populateObject(Object instance, String text, JsonOptions options) {
        populateObjectCore(instance, text, options);
        notifyJsonLoaded(instance);
    }
    /** Allows descriptors to restore explicit values before notifying the loaded root. */
    static void populateObjectCore(Object instance, String text, JsonOptions options) {
        engine(options).populate(Objects.requireNonNull(instance, "instance"), text);
    }

    //  ● Files
    /** Saves UTF-8 JSON with shared defaults. */
    public static void saveToFile(Object instance, Path filePath) throws IOException {
        saveToFile(instance, filePath, null);
    }
    /** Creates missing parent directories and saves UTF-8 JSON. */
    public static void saveToFile(Object instance, Path filePath, JsonOptions options) throws IOException {
        String text = serialize(instance, options);
        if (filePath.getParent() != null) {
            Files.createDirectories(filePath.getParent());
        }
        Files.writeString(filePath, text);
    }
    /** Updates an existing instance if the file exists. */
    public static void loadFromFile(Object instance, Path filePath) throws IOException {
        loadFromFile(instance, filePath, null);
    }
    /** Updates an existing instance with optional settings if the file exists. */
    public static void loadFromFile(Object instance, Path filePath, JsonOptions options) throws IOException {
        if (!Files.notExists(filePath)) {
            populateObject(instance, Files.readString(filePath), options);
        }
    }
    /** Returns a new root or null when the file is absent. */
    public static <T> T loadFromFile(Class<T> type, Path filePath) throws IOException {
        return loadFromFile(type, filePath, null);
    }
    /** Returns a new root using optional settings or null when the file is absent. */
    public static <T> T loadFromFile(Class<T> type, Path filePath, JsonOptions options) throws IOException {
        return Files.notExists(filePath) ? null : deserialize(Files.readString(filePath), type, options);
    }
}
