/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package minierp.remapp.apphost;

import org.junit.jupiter.api.Test;
import tripous.Json;
import tripous.data.ConfigDialogEntry;
import tripous.data.ConfigDialogPacket;
import tripous.data.ConfigPropertyDef;
import tripous.data.ConfigScope;

import static org.junit.jupiter.api.Assertions.*;

/** Checks the effective preference before the workspace is created. */
class AppHostUITest {
    //  ● Theme settings
    /** Uses canonical names and falls back to Dark for absent or obsolete user themes. */
    @Test
    void readsUserTheme() {
        var packet = new ConfigDialogPacket();
        var definition = new ConfigPropertyDef();
        definition.setName("ui.theme");
        var entry = new ConfigDialogEntry(definition, "FOREST", null);
        packet.scopes().put(ConfigScope.System, new ConfigDialogEntry[] {entry});
        assertEquals("Dark", AppHostUI.readTheme(Json.serialize(packet)));
        packet.scopes().put(ConfigScope.User, new ConfigDialogEntry[] {entry});
        assertEquals("Forest", AppHostUI.readTheme(Json.serialize(packet)));
        entry.setValue("Obsolete");
        assertEquals("Dark", AppHostUI.readTheme(Json.serialize(packet)));
    }
}
