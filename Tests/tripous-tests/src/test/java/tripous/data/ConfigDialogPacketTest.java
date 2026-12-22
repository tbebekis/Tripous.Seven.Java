/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.data;

import org.junit.jupiter.api.Test;
import tripous.Json;
import tripous.UserLevel;

import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/** Verifies the JSON contracts shared with the .NET configuration dialog. */
class ConfigDialogPacketTest {
    //  ● Definitions and values
    /** Reads .NET settings in application display order, including empty scopes and omitted fields. */
    @Test
    void readsDotNetPacket() {
        String text = """
                {"Scopes":{
                  "User":[
                    {"Definition":{"GroupName":"Προβολή","SecurityLevel":"User, Admin","Kind":"Lookup",
                       "DefaultValue":"en","Scopes":"Company, User","TypeName":"Languages",
                       "Name":"Language","TitleKey":"DisplayLanguage"},
                     "Value":"el","Choices":{"el":"Ελληνικά","en":"English"}},
                    {"Definition":{"SecurityLevel":"None","Kind":"String","Scopes":"All",
                       "Name":"Note","TitleKey":"Note"}}],
                  "Company":[],
                  "System":[{"Definition":{"SecurityLevel":"None","Kind":"Boolean","Scopes":"All",
                      "Name":"Flag","TitleKey":"Flag"},"Value":"true"}]}}
                """;
        var packet = Json.deserialize(text, ConfigDialogPacket.class);
        assertEquals(List.of(ConfigScope.User, ConfigScope.Company, ConfigScope.System),
                List.copyOf(packet.scopes().keySet()));
        assertEquals(0, packet.scopes().get(ConfigScope.Company).length);
        assertEquals("true", packet.scopes().get(ConfigScope.System)[0].value());
        var entries = packet.scopes().get(ConfigScope.User);
        assertEquals(2, entries.length);
        var language = entries[0];
        assertEquals("el", language.value());
        assertEquals(List.of("el", "en"), List.copyOf(language.choices().keySet()));
        assertEquals("Ελληνικά", language.choices().get("el"));
        var definition = language.definition();
        assertEquals(ConfigValueKind.Lookup, definition.kind());
        assertEquals("DisplayLanguage", definition.titleKey());
        assertEquals("Προβολή", definition.groupName());
        assertEquals(EnumSet.of(UserLevel.User, UserLevel.Admin), definition.securityLevel());
        assertEquals(EnumSet.of(ConfigScope.Company, ConfigScope.User), definition.scopes());
        assertNull(entries[1].value());
        assertNull(entries[1].choices());
        assertEquals(EnumSet.allOf(ConfigScope.class), entries[1].definition().scopes());
        assertEquals(Json.deserialize(text, Map.class), Json.deserialize(Json.serialize(packet), Map.class));
    }
    /** Omits the application callback and keeps empty lookup choices distinct from missing choices. */
    @Test
    void transfersEntryWithoutCallback() {
        var definition = new ConfigPropertyDef().setKind(ConfigValueKind.Lookup)
                .setApplyValueFunc((def, value) -> fail("Unexpected callback"));
        definition.setName("Theme");
        var entry = new ConfigDialogEntry(definition, "", Map.of());
        String text = Json.serialize(entry);
        assertFalse(text.contains("ApplyValueFunc"));
        var copy = Json.deserialize(text, ConfigDialogEntry.class);
        assertNull(copy.definition().applyValueFunc());
        assertEquals("", copy.value());
        assertEquals(Map.of(), copy.choices());
        assertTrue(new ConfigDialogPacket().scopes().isEmpty());
    }

    //  ● Changes
    /** Preserves null entries, empty strings, textual Booleans and submission order. */
    @Test
    void transfersChanges() {
        var values = new LinkedHashMap<String, String>();
        values.put("Note", "Αθήνα");
        values.put("Flag", "false");
        values.put("Empty", "");
        values.put("Clear", null);
        var changes = new ConfigDialogChanges(ConfigScope.User, values);
        String text = Json.serialize(changes);
        var copy = Json.deserialize(text, ConfigDialogChanges.class);
        assertEquals(ConfigScope.User, copy.scope());
        assertEquals(values, copy.values());
        assertEquals(List.copyOf(values.keySet()), List.copyOf(copy.values().keySet()));
        assertEquals("User", Json.deserialize(text, Map.class).get("Scope"));
        assertNull(Json.deserialize("{\"Scope\":\"Company\"}", ConfigDialogChanges.class).values());
    }
}
