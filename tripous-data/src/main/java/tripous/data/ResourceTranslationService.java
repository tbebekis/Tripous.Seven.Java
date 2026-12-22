/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.data;

import tripous.Sys;
import tripous.Texts;

import java.sql.SQLException;
import java.util.Objects;
import java.util.TreeMap;
import java.util.UUID;

/** Projects system resources into an editor table and persists individual translations. */
public final class ResourceTranslationService {
    private static final String where = " where LanguageId = :LanguageId and ResKey = :ResKey";

    //  ● Private methods
    /** Validates the configured resource table before composing SQL. */
    private static String resourceTable() {
        String table = DbConfig.sysStrResTableName();
        DataTableDef.validateIdentifier(table);
        return table;
    }
    /** Requires a nonblank resource key while preserving its original spelling. */
    private static void checkKey(String key) {
        if (key == null || key.isBlank()) {
            throw new IllegalArgumentException("A resource key is required.");
        }
    }
    /** Requests a reload only after a successful database operation. */
    private static void invalidateCache() {
        if (Texts.current() instanceof SysStrResLocalizer localizer) {
            localizer.markDirty();
        }
    }
    /** Retries a competing insert once as an update in a fresh transaction. */
    private static void saveValue(SqlStore store, String table, String languageId, String key, String value,
                                  SqlParams params) throws SQLException {
        TripousSqlException duplicate = null;
        while (true) {
            try (var context = store.beginTransactionContext()) {
                Object id = store.selectResult(context, "select Id from " + table + where, null, params);
                if (id != null) {
                    store.execSql(context, "update " + table + " set ResValue = :ResValue where Id = :Id",
                            new SqlParams().add("Id", id).add("ResValue", value));
                } else {
                    if (duplicate != null) {
                        Sys.logError(duplicate);
                        throw duplicate;
                    }
                    duplicate = insertResource(store, context, table, languageId, key, value);
                    if (duplicate != null) {
                        context.rollback();
                        continue;
                    }
                }
                context.commit();
                return;
            }
        }
    }
    /** Projects stored values without synthesizing fallbacks for untranslated cells. */
    private static DataTable project(DataTable tblLanguages, DataTable tblSource) {
        var tblResult = new DataTable();
        tblResult.setName("ResourceTranslations");
        var colKey = new DataColumn<>("ResKey", String.class, "Resource Key");
        tblResult.addColumn(colKey);
        var columns = new TreeMap<String, DataColumn<String>>(String.CASE_INSENSITIVE_ORDER);
        for (var language : tblLanguages.rows()) {
            String id = (String) language.get("Id");
            String code = (String) language.get("Code");
            String culture = Objects.toString(language.get("CultureName"), "");
            String caption = Objects.toString(language.get("Name"), code);
            var col = new DataColumn<>("Lang_" + (columns.size() + 1), String.class, caption);
            col.extendedProperties().put("LanguageId", id);
            col.extendedProperties().put("IsEnglish", isEnglish(code, culture));
            if (columns.putIfAbsent(id, col) != null) {
                throw new IllegalStateException("Duplicate language identifier: " + id);
            }
            tblResult.addColumn(col);
        }
        var rows = new TreeMap<String, DataRow>(String.CASE_INSENSITIVE_ORDER);
        for (var translation : tblSource.rows()) {
            var col = columns.get((String) translation.get("LanguageId"));
            if (col != null) {
                String key = (String) translation.get("ResKey");
                var row = rows.computeIfAbsent(key, name -> {
                    var item = tblResult.addEmptyRow();
                    item.set(colKey, name);
                    return item;
                });
                row.set(col, (String) translation.get("ResValue"));
            }
        }
        colKey.setReadOnly(true);
        for (var col : columns.values()) {
            col.setReadOnly(Boolean.TRUE.equals(col.extendedProperties().get("IsEnglish")));
        }
        tblResult.acceptChanges();
        return tblResult;
    }

    //  ● Construction
    /** Prevents construction of this static service. */
    private ResourceTranslationService() {
    }

    //  ● Shared resource operations
    /** Recognizes English by language code or culture name. */
    static boolean isEnglish(String code, String culture) {
        return "en".equalsIgnoreCase(code) || culture.equalsIgnoreCase("en")
                || culture.regionMatches(true, 0, "en-", 0, 3);
    }
    /** Reads all stored translations in key order. */
    static String selectResourcesSql(String table) {
        return "select LanguageId, ResKey, ResValue from " + table + " order by ResKey";
    }
    /** Leaves duplicate recovery to the caller that owns the transaction. */
    static TripousSqlException insertResource(SqlStore store, SqlTransactionContext context, String table,
                                              String languageId, String key, String value) throws SQLException {
        String sql = "insert into " + table + " (Id, LanguageId, ResKey, ResValue)"
                + " values (:Id, :LanguageId, :ResKey, :ResValue)";
        var params = new SqlParams().add("Id", UUID.randomUUID().toString()).add("LanguageId", languageId)
                .add("ResKey", key).add("ResValue", value);
        return store.insertOrGetDuplicate(context, sql, params);
    }

    //  ● Translation editor
    /** Returns one column per active language with read-only keys and English source text. */
    public static DataTable load(SqlStore store) throws SQLException {
        String languages = DbConfig.sysLangTableName();
        DataTableDef.validateIdentifier(languages);
        String table = resourceTable();
        String sql = "select Id, Code, Name, CultureName from " + languages
                + " where (IsActive is not null and IsActive <> 0)"
                + " order by case when IsDefault is not null and IsDefault <> 0 then 1 else 0 end desc, Code";
        try (var tblLanguages = store.select(sql);
             var tblSource = store.select(selectResourcesSql(table))) {
            return project(tblLanguages, tblSource);
        }
    }
    /** Saves one translation, deleting only that language's entry for a null or blank value. */
    public static void save(SqlStore store, String languageId, String key, String value) throws SQLException {
        if (languageId == null || languageId.isBlank()) {
            throw new IllegalArgumentException("A language identifier is required.");
        }
        checkKey(key);
        String table = resourceTable();
        var params = new SqlParams().add("LanguageId", languageId).add("ResKey", key);
        if (value == null || value.isBlank()) {
            store.execSql("delete from " + table + where, params);
        } else {
            saveValue(store, table, languageId, key, value, params);
        }
        invalidateCache();
    }
    /** Removes the resource key from all languages, including inactive ones. */
    public static void deleteResourceKey(SqlStore store, String key) throws SQLException {
        checkKey(key);
        store.execSql("delete from " + resourceTable() + " where ResKey = :ResKey", new SqlParams().add("ResKey", key));
        invalidateCache();
    }
}
