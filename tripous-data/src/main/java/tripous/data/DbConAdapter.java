/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.data;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Properties;
import java.util.TreeMap;

/** Interprets ordered connection options using one database server's keyword definitions. */
public abstract class DbConAdapter {
    private final List<DbConPropDef> definitions;
    private final Map<String, DbConPropType> keys = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);

    //  ● Definitions
    /** Registers each spelling once and rejects ambiguous definitions in this adapter. */
    private void register(String key, DbConPropType type) {
        if (key == null || key.isBlank()) {
            return;
        }
        DbConPropType previous = keys.putIfAbsent(key, type);
        if (previous != null && previous != type) {
            throw new IllegalArgumentException(getClass().getName() + " assigns '" + key
                    + "' to both " + previous + " and " + type + ".");
        }
    }

    //  ● Text encoding
    /** Quotes significant whitespace, syntax characters and control characters without exposing values in errors. */
    private static String encodeValue(String value) {
        if (value.indexOf(0) >= 0) {
            throw new IllegalArgumentException("Invalid connection option syntax.");
        }
        if (value.chars().anyMatch(ch -> ch == ';' || ch == '=' || ch == '"' || ch == '\''
                || Character.isISOControl(ch) || OptionReader.isSpace(ch))) {
            return "\"" + value.replace("\"", "\"\"") + "\"";
        }
        return value;
    }

    //  ● Construction
    /** Takes an immutable snapshot of the definitions and indexes their accepted names. */
    protected DbConAdapter(List<DbConPropDef> definitions) {
        this.definitions = List.copyOf(definitions);
        for (DbConPropDef def : this.definitions) {
            register(def.propType().name(), def.propType());
            register(def.nativeKey(), def.propType());
            for (String alias : def.aliases()) {
                register(alias, def.propType());
            }
        }
    }

    //  ● Properties
    /** Returns the database server handled by this adapter. */
    public abstract DbServerType serverType();
    /** Returns immutable definitions in declaration order. */
    public final List<DbConPropDef> propDefs() {
        return definitions;
    }
    /** Returns whether the adapter declares this logical property. */
    public final boolean isValid(DbConPropType type) {
        return definitions.stream().anyMatch(def -> def.propType() == type);
    }

    //  ● Parsing
    /** Parses every occurrence in order and rejects malformed or conflicting options. */
    public final DbConProps parse(String connectionString) {
        var reader = new OptionReader(connectionString);
        var props = new DbConProps();
        while (reader.hasNext()) {
            String key = reader.readKey();
            String value = reader.readValue();
            readOption(props, keys.getOrDefault(key, DbConPropType.Other), key, value);
        }
        return props;
    }
    /** Allows an adapter to split a composite option before merging each component. */
    protected void readOption(DbConProps props, DbConPropType type, String key, String value) {
        merge(props, type, key, value);
    }
    /** Keeps the first spelling and compares decoded values exactly, including whitespace. */
    protected static void merge(DbConProps props, DbConPropType type, String key, String value) {
        for (DbConProp prop : props) {
            if (prop.propType() != type || (type == DbConPropType.Other && !key.equalsIgnoreCase(prop.keyword()))) {
                continue;
            }
            if (!Objects.equals(prop.value(), value)) {
                throw new IllegalArgumentException("Conflicting connection options '" + prop.keyword()
                        + "' and '" + key + "' (" + type + ").");
            }
            return;
        }
        props.add(new DbConProp(type, key, value));
    }

    //  ● Tripous output
    /** Builds the basic logical options for a new connection without applying editor defaults. */
    protected DbConProps createProperties(String server, String database, String userName, String password) {
        var props = new DbConProps();
        props.add(new DbConProp(DbConPropType.Server, null, server));
        props.add(new DbConProp(DbConPropType.Database, null, database));
        props.add(new DbConProp(DbConPropType.UserId, null, userName));
        props.add(new DbConProp(DbConPropType.Password, null, password));
        return props;
    }
    /** Creates a Tripous connection string. Null options are omitted and empty values are retained. */
    public final String createConnectionString(String server, String database, String userName, String password) {
        return toConnectionString(createProperties(server, database, userName, password));
    }
    /** Uses standard names for logical options and preserves the spelling of additional driver keys. */
    protected String outputKey(DbConProp prop) {
        if (prop.propType() != DbConPropType.Other) {
            return prop.propType().name();
        }
        String key = prop.keyword();
        if (key == null || key.isEmpty() || OptionReader.isSpace(key.charAt(0))
                || OptionReader.isSpace(key.charAt(key.length() - 1)) || key.indexOf(';') >= 0
                || key.chars().anyMatch(Character::isISOControl)) {
            throw new IllegalArgumentException("Invalid additional connection keyword.");
        }
        return key;
    }
    /** Writes ordered Tripous text without mutating the source. Applies the same conflict rules as parsing. */
    public final String toConnectionString(DbConProps props) {
        var options = new DbConProps();
        for (var prop : props) {
            if (prop.value() != null) {
                String key = outputKey(prop);
                readOption(options, keys.getOrDefault(key, DbConPropType.Other), key, prop.value());
            }
        }
        var result = new StringBuilder();
        for (var option : options) {
            result.append(outputKey(option).replace("=", "==")).append('=')
                    .append(encodeValue(option.value())).append(';');
        }
        return result.toString();
    }

    //  ● JDBC output
    /** Builds a single JDBC endpoint without applying editor defaults. */
    protected static String endpoint(DbConProps props) {
        String server = props.hasProp(DbConPropType.Server) ? props.getValue(DbConPropType.Server) : "";
        if (server.matches(".*[/?#;@,].*") || server.chars().anyMatch(Character::isWhitespace)) {
            throw new IllegalArgumentException("Invalid JDBC server name.");
        }
        if (server.contains(":") && !server.startsWith("[")) {
            if (!server.matches("[0-9a-fA-F.]*:[0-9a-fA-F.:]*:[0-9a-fA-F.:]*")) {
                throw new IllegalArgumentException("Specify the server and port separately.");
            }
            server = "[" + server + "]";
        }
        if (props.find(DbConPropType.Port) != null) {
            String port = props.getValue(DbConPropType.Port);
            if (server.isEmpty() || port == null || !port.matches("[0-9]+")) {
                throw new IllegalArgumentException("A JDBC port requires a server and a numeric port.");
            }
            return server + ":" + port;
        }
        return server;
    }
    /** Encodes a database name as one UTF-8 URL path component. */
    protected static String encodedDatabase(DbConProps props) {
        if (!props.hasProp(DbConPropType.Database)) {
            return "";
        }
        return URLEncoder.encode(props.getValue(DbConPropType.Database), StandardCharsets.UTF_8)
                .replace("+", "%20").replace("*", "%2A").replace("%7E", "~");
    }
    /** Builds the driver URL from the logical properties of this connection. */
    protected abstract String jdbcUrl(DbConProps props);
    /** Combines the driver URL, directly mapped properties and additional driver options. */
    public final JdbcConnectionSettings construct(DbConProps props) {
        Objects.requireNonNull(props, "props");
        String url = jdbcUrl(props);
        var properties = new Properties();
        for (DbConPropDef def : definitions) {
            String key = def.nativeKey();
            if (key != null && !key.isBlank()) {
                DbConProp prop = props.find(def.propType());
                if (prop != null && prop.value() != null) {
                    properties.setProperty(key, prop.value());
                }
            }
        }
        for (DbConProp prop : props) {
            if (prop.propType() == DbConPropType.Other && prop.value() != null) {
                properties.setProperty(prop.keyword(), prop.value());
            }
        }
        return new JdbcConnectionSettings(url, properties);
    }
    /** Converts Tripous, native or mixed key-value input into JDBC settings. */
    public final JdbcConnectionSettings toJdbcConnectionSettings(String connectionString) {
        return construct(parse(connectionString));
    }

    /** Per-call cursor that preserves duplicate keys and keeps values out of syntax errors. */
    private static final class OptionReader {
        private final String text;
        private int index;

        //  ● Scanning
        /** Matches the Unicode whitespace accepted by the C# reader. */
        private static boolean isSpace(int ch) {
            return Character.isSpaceChar(ch) || (ch >= 9 && ch <= 13) || ch == 0x85;
        }
        /** Returns the current token without trailing syntactic whitespace. */
        private String token(int start, int end) {
            while (end > start && isSpace(text.charAt(end - 1))) {
                end--;
            }
            return text.substring(start, end);
        }
        /** Skips whitespace outside quoted values. */
        private void skipWhitespace() {
            while (index < text.length() && isSpace(text.charAt(index))) {
                index++;
            }
        }
        /** Reads a quoted value, decoding doubled delimiters and checking its boundary. */
        private String readQuoted(char quote) {
            index++;
            var result = new StringBuilder();
            while (index < text.length()) {
                char ch = text.charAt(index++);
                if (ch != quote) {
                    result.append(ch);
                } else if (index < text.length() && text.charAt(index) == quote) {
                    result.append(quote);
                    index++;
                } else {
                    skipWhitespace();
                    if (index < text.length() && text.charAt(index) != ';') {
                        throw new IllegalArgumentException("Expected a delimiter after a quoted connection option.");
                    }
                    return result.toString();
                }
            }
            throw new IllegalArgumentException("Unterminated quoted connection option.");
        }

        //  ● Construction
        /** Starts at the beginning of a single connection string. */
        private OptionReader(String text) {
            this.text = Objects.requireNonNull(text, "connectionString");
            if (text.indexOf(0) >= 0) {
                throw new IllegalArgumentException("Invalid connection option syntax.");
            }
        }

        //  ● Options
        /** Advances over empty entries to the next keyword, if any. */
        boolean hasNext() {
            skipWhitespace();
            while (index < text.length() && text.charAt(index) == ';') {
                index++;
                skipWhitespace();
            }
            return index < text.length();
        }
        /** Reads the keyword up to the first unescaped equals sign. */
        String readKey() {
            int start = index;
            while (index < text.length()) {
                char ch = text.charAt(index++);
                if (ch == ';') {
                    break;
                }
                if (ch == '=') {
                    if (index < text.length() && text.charAt(index) == '=') {
                        index++;
                    } else if (index > start + 1) {
                        String key = token(start, index - 1);
                        if (key.chars().anyMatch(Character::isISOControl)) {
                            break;
                        }
                        return key.replace("==", "=");
                    } else {
                        break;
                    }
                }
            }
            throw new IllegalArgumentException("Expected a connection keyword and value.");
        }
        /** Decodes a quoted value or strips surrounding whitespace from an unquoted value. */
        String readValue() {
            skipWhitespace();
            int start = index;
            if (index < text.length()) {
                char first = text.charAt(index);
                if (first == '"' || first == '\'') {
                    return readQuoted(first);
                }
            }
            while (index < text.length() && text.charAt(index) != ';') {
                index++;
            }
            String value = token(start, index);
            if (value.endsWith("'") || value.endsWith("\"")
                    || value.chars().anyMatch(ch -> Character.isISOControl(ch) && !isSpace(ch))) {
                throw new IllegalArgumentException("Invalid unquoted connection value.");
            }
            return value;
        }
    }
}
