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

import java.util.EnumSet;

import static org.junit.jupiter.api.Assertions.*;

/** Verifies the public field flag and presentation contracts shared with C#. */
class FieldFlagsTest {
    //  ● Field flags
    /** Preserves every name, bit position and combination independently of ordinal values. */
    @Test
    void matchesFieldFlagCodes() {
        String[] names = ("None Hidden ReadOnly ReadOnlyUI ReadOnlyEdit Required Boolean Memo LargeMemo "
                + "Image ImagePath NoInsertUpdate ForeignKey Extra").split(" ");
        assertEquals(names.length, FieldFlags.values().length);
        for (int i = 0; i < names.length; i++) {
            var flag = FieldFlags.valueOf(names[i]);
            assertEquals(i == 0 ? 0 : 1 << (i - 1), flag.value(), names[i]);
            assertEquals("\"" + names[i] + "\"", Json.serialize(flag));
            assertSame(flag, Json.deserialize(Json.serialize(flag), FieldFlags.class));
        }
        for (int mask = 0; mask <= 0x1fff; mask++) {
            var flags = FieldFlags.fromMask(mask);
            assertFalse(flags.contains(FieldFlags.None));
            assertEquals(mask, FieldFlags.toMask(flags));
        }
    }
    /** Zero has no flags and an unknown bit must never silently disappear. */
    @Test
    void handlesEmptyCombinedAndUnknownFlags() {
        assertTrue(FieldFlags.fromMask(0).isEmpty());
        assertEquals(0, FieldFlags.toMask(EnumSet.of(FieldFlags.None)));
        assertEquals(0x11, FieldFlags.toMask(EnumSet.of(FieldFlags.None, FieldFlags.Hidden, FieldFlags.Required)));
        assertEquals(EnumSet.of(FieldFlags.NoInsertUpdate, FieldFlags.Extra), FieldFlags.fromMask(0x1400));
        assertThrows(IllegalArgumentException.class, () -> FieldFlags.fromMask(0x2001));
        assertThrows(IllegalArgumentException.class, () -> FieldFlags.fromMask(-1));
    }

    //  ● Display modes
    /** Checks stable numeric codes and names used in JSON. */
    @Test
    void matchesDateTimeDisplayModes() {
        String[] names = {"Default", "DateOnly", "TimeOnly", "SeparateDateAndTime"};
        assertEquals(names.length, DateTimeDisplayMode.values().length);
        for (int i = 0; i < names.length; i++) {
            var mode = DateTimeDisplayMode.valueOf(names[i]);
            assertEquals(i, mode.value());
            assertEquals("\"" + names[i] + "\"", Json.serialize(mode));
            assertSame(mode, Json.deserialize(Json.serialize(mode), DateTimeDisplayMode.class));
        }
    }
}
