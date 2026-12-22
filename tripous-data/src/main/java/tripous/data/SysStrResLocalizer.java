/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.data;

import tripous.ILocalizer;
import tripous.Sys;
import tripous.TripousRuntimeException;

import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;
import java.util.function.Supplier;

/** Resolves display text from a lazily loaded cache of system languages and resources. */
public class SysStrResLocalizer implements ILocalizer {
    private record Language(String id, String code, String culture, boolean isDefault) {
    }

    private final Object lock = new Object();
    private final SqlStore store;
    private final Supplier<String> cultureName;
    private final String languageTable;
    private final String resourceTable;
    private List<Language> languages;
    private Map<String, Map<String, String>> resources;
    private String englishId;
    private boolean dirty = true;
    private volatile boolean autoInsertMissingKeys = true;

    //  ● Private methods
    /** Loads both tables in one transaction and publishes only committed data. */
    private void ensureLoaded() {
        if (!dirty) {
            return;
        }
        String sql = "select Id, Code, CultureName, IsDefault, IsActive from " + languageTable + " order by Code";
        try (var context = store.beginTransactionContext();
             var tblLanguages = store.select(context, sql);
             var tblResources = store.select(context, ResourceTranslationService.selectResourcesSql(resourceTable))) {
            var active = new ArrayList<Language>();
            String english = null;
            for (var row : tblLanguages.rows()) {
                if (Sys.toBoolean(row.get("IsActive"))) {
                    String id = (String) row.get("Id");
                    String code = (String) row.get("Code");
                    String culture = Objects.toString(row.get("CultureName"), "");
                    active.add(new Language(id, code, culture, Sys.toBoolean(row.get("IsDefault"))));
                    if (english == null && (code.equalsIgnoreCase("en") || culture.equalsIgnoreCase("en")
                            || culture.regionMatches(true, 0, "en-", 0, 3))) {
                        english = id;
                    }
                }
            }
            var loaded = new TreeMap<String, Map<String, String>>(String.CASE_INSENSITIVE_ORDER);
            for (var row : tblResources.rows()) {
                loaded.computeIfAbsent((String) row.get("LanguageId"), id -> new TreeMap<>(String.CASE_INSENSITIVE_ORDER))
                        .putIfAbsent((String) row.get("ResKey"), (String) row.get("ResValue"));
            }
            context.commit();
            languages = active;
            resources = loaded;
            englishId = english;
            dirty = false;
        } catch (SQLException ex) {
            throw new TripousRuntimeException(ex);
        }
    }
    /** Prefers an exact culture, then its base language, the default language and English. */
    private String findLanguage(String culture) {
        String name = Objects.requireNonNullElse(culture, "");
        int separator = name.indexOf('-');
        String code = separator < 0 ? name : name.substring(0, separator);
        String byCode = null;
        String byDefault = null;
        for (var language : languages) {
            if (!name.isEmpty() && language.culture().equalsIgnoreCase(name)) {
                return language.id();
            }
            if (byCode == null && language.code().equalsIgnoreCase(code)) {
                byCode = language.id();
            }
            if (byDefault == null && language.isDefault()) {
                byDefault = language.id();
            }
        }
        return byCode != null ? byCode : byDefault != null ? byDefault : englishId;
    }
    /** Returns the stored text without applying a fallback. */
    private String find(String languageId, String key) {
        var entries = languageId == null || languageId.isBlank() ? null : resources.get(languageId);
        return entries == null ? null : entries.get(key);
    }
    /** Falls back directly to English when the selected translation is absent or blank. */
    private String resolve(String languageId, String key, String fallback) {
        String value = find(languageId, key);
        if (value == null || value.isBlank()) {
            value = find(englishId, key);
        }
        String text = fallback == null ? key : fallback;
        if (value == null && autoInsertMissingKeys && englishId != null) {
            try {
                value = insertMissingEnglishKey(key, text);
            } catch (SQLException ex) {
                throw new TripousRuntimeException(ex);
            }
        }
        return value == null || value.isBlank() ? text : value;
    }
    /** Caches the first committed value, reading a competing insert only after rollback. */
    private String insertMissingEnglishKey(String key, String value) throws SQLException {
        String sql = "select ResValue from " + resourceTable + " where LanguageId = :LanguageId and ResKey = :ResKey";
        var params = new SqlParams().add("LanguageId", englishId).add("ResKey", key);
        TripousSqlException duplicate = null;
        try (var context = store.beginTransactionContext()) {
            var existing = store.selectResults(context, sql, params);
            if (existing != null) {
                value = (String) existing.get("ResValue");
            } else {
                duplicate = ResourceTranslationService.insertResource(store, context, resourceTable, englishId, key, value);
            }
            if (duplicate == null) {
                context.commit();
            } else {
                context.rollback();
            }
        }
        if (duplicate != null) {
            var winner = store.selectResults(sql, params);
            if (winner == null) {
                Sys.logError(duplicate);
                throw duplicate;
            }
            value = (String) winner.get("ResValue");
        }
        resources.computeIfAbsent(englishId, id -> new TreeMap<>(String.CASE_INSENSITIVE_ORDER)).put(key, value);
        return value;
    }
    /** Overlays only nonblank translations on the supplied copy. */
    private void copyResources(String languageId, Map<String, String> result) {
        var entries = languageId == null ? null : resources.get(languageId);
        if (entries != null) {
            entries.forEach((key, value) -> {
                if (!value.isBlank()) {
                    result.put(key, value);
                }
            });
        }
    }

    //  ● Construction
    /** Uses the current JVM display locale on each implicit language lookup. */
    public SysStrResLocalizer(SqlStore store) {
        this(store, () -> Locale.getDefault(Locale.Category.DISPLAY).toLanguageTag());
    }
    /** Uses the supplied UI culture name for the calling session. */
    public SysStrResLocalizer(SqlStore store, Supplier<String> cultureName) {
        this.store = Objects.requireNonNull(store, "store");
        this.cultureName = Objects.requireNonNull(cultureName, "cultureName");
        languageTable = DbConfig.sysLangTableName();
        resourceTable = DbConfig.sysStrResTableName();
        DataTableDef.validateIdentifier(languageTable);
        DataTableDef.validateIdentifier(resourceTable);
    }

    //  ● Cache
    /** Returns an independent case-insensitive copy without inserting missing keys. */
    public Map<String, String> getResources(String cultureName) {
        synchronized (lock) {
            ensureLoaded();
            var result = new TreeMap<String, String>(String.CASE_INSENSITIVE_ORDER);
            copyResources(englishId, result);
            copyResources(findLanguage(cultureName), result);
            return result;
        }
    }
    /** Requests a reload on the next lookup. */
    public void markDirty() {
        synchronized (lock) {
            dirty = true;
        }
    }

    //  ● Lookup
    /** Resolves a key in the current UI language. */
    @Override
    public String getText(String key) {
        return getText(key, null);
    }
    /** Resolves a key using the current culture and an optional fallback. */
    @Override
    public String getText(String key, String fallback) {
        if (key == null || key.isBlank()) {
            return fallback;
        }
        String culture = cultureName.get();
        synchronized (lock) {
            ensureLoaded();
            return resolve(findLanguage(culture), key, fallback);
        }
    }
    /** Uses a system language primary key directly, independently of the current culture. */
    @Override
    public String getText(String languageId, String key, String fallback) {
        if (key == null || key.isBlank()) {
            return fallback;
        }
        synchronized (lock) {
            ensureLoaded();
            return resolve(languageId, key, fallback);
        }
    }

    //  ● Properties
    /** Returns whether missing English resources are created. Enabled by default. */
    public boolean autoInsertMissingKeys() {
        return autoInsertMissingKeys;
    }
    /** Enables or disables automatic insertion of missing English resources. */
    public void setAutoInsertMissingKeys(boolean value) {
        autoInsertMissingKeys = value;
    }
}
