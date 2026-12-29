/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package minierp.remapp.apphost;

import java.util.HashMap;
import java.util.Map;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** Checks the session dictionary independently of the global JavaFX lifetime. */
class SessionLocalizerTest {
    //  ● Session resources
    /** Preserves the original dictionary and distinguishes explicit language requests. */
    @Test
    void resolvesSessionKeys() {
        var values = new HashMap<>(Map.of("Close", "Dismiss"));
        var localizer = new SessionLocalizer(Map.of("StringResources", values));
        values.clear();
        assertEquals("Dismiss", localizer.getText("CLOSE"));
        assertEquals("MissingKey", localizer.getText("MissingKey"));
        assertEquals("Default", localizer.getText("MissingKey", "Default"));
        assertEquals("Close", localizer.getText("en-US", "Close", null));
        assertEquals("Default", localizer.getText("en-US", "Close", "Default"));
    }
    /** Allows an empty dictionary but rejects missing, ambiguous or malformed entries. */
    @Test
    void validatesPacket() {
        assertEquals("Key", new SessionLocalizer(Map.of("StringResources", Map.of())).getText("Key"));
        assertThrows(IllegalStateException.class, () -> new SessionLocalizer(Map.of()));
        assertThrows(IllegalStateException.class,
                () -> new SessionLocalizer(Map.of("StringResources", Map.of("Key", 1))));
        assertThrows(IllegalStateException.class,
                () -> new SessionLocalizer(Map.of("StringResources", Map.of("Key", "One", "KEY", "Two"))));
    }
}
