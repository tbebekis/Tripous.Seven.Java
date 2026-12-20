/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.data;

import java.util.Objects;
import java.util.Properties;

/** Immutable JDBC adapter output before provider-specific runtime normalization. */
public final class JdbcConnectionSettings {
    private final String url;
    private final Properties properties = new Properties();

    //  ● Construction
    /** Snapshots all string properties, including inherited defaults. */
    public JdbcConnectionSettings(String url, Properties properties) {
        this.url = Objects.requireNonNull(url, "url");
        for (String key : properties.stringPropertyNames()) {
            this.properties.setProperty(key, properties.getProperty(key));
        }
    }

    //  ● Properties
    /** Returns the JDBC URL with any runtime placeholders intact. */
    public String url() {
        return url;
    }
    /** Returns an independent copy that the caller or JDBC driver may modify. */
    public Properties properties() {
        var copy = new Properties();
        copy.putAll(properties);
        return copy;
    }
}
