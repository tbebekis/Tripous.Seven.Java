/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.data;

import java.util.EnumSet;
import java.util.Set;

/** Field behavior shared with C# descriptors. Use an EnumSet to combine flags. */
public enum FieldFlags {
    /** No optional behavior. An empty set represents the same value. */
    None(0),
    /** Hides the field in generated displays. */
    Hidden(1),
    /** Marks the field as read-only. */
    ReadOnly(2),
    /** Makes bound controls read-only. */
    ReadOnlyUI(4),
    /** Allows editing only when inserting a row. */
    ReadOnlyEdit(8),
    /** Requires a value. */
    Required(0x10),
    /** Interprets an integer field as a Boolean. */
    Boolean(0x20),
    /** Displays multiline text. */
    Memo(0x40),
    /** Displays large multiline text. */
    LargeMemo(0x80),
    /** Identifies image data. */
    Image(0x100),
    /** Identifies a path to an image. */
    ImagePath(0x200),
    /** Omits the field from generated INSERT and UPDATE statements. */
    NoInsertUpdate(0x400),
    /** Identifies a foreign key. */
    ForeignKey(0x800),
    /** Identifies a field absent from the database table. */
    Extra(0x1000);

    private final int value;

    //  ● Construction
    /** Associates the flag with its stable C# bit value. */
    FieldFlags(int value) {
        this.value = value;
    }

    //  ● Numeric representation
    /** Returns the stable value of this flag. */
    public int value() {
        return value;
    }
    /** Combines flags into a mask. None contributes no bits. */
    public static int toMask(Set<FieldFlags> flags) {
        int mask = 0;
        for (var flag : flags) {
            mask |= flag.value;
        }
        return mask;
    }
    /** Decodes known flags, representing zero by an empty set and rejecting unknown bits. */
    public static EnumSet<FieldFlags> fromMask(int mask) {
        var flags = EnumSet.noneOf(FieldFlags.class);
        for (var flag : values()) {
            if ((mask & flag.value) != 0) {
                flags.add(flag);
                mask &= ~flag.value;
            }
        }
        if (mask != 0) {
            throw new IllegalArgumentException("Unknown field flag bits: " + mask);
        }
        return flags;
    }
}
