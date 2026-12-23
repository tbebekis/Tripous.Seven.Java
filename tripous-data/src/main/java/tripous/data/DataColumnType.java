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
import java.util.StringJoiner;

/** Presentation flags for a SELECT output column, independent of its storage type. */
public enum DataColumnType {
    Text(1),
    Boolean(2),
    Date(4),
    DateTime(8),
    Integer(16),
    Decimal(32),
    Currency(64),
    Image(128),
    Memo(256),
    Lookup(512);

    private final int value;

    //  ● Construction
    /** Associates a presentation flag with its C# bit value. */
    DataColumnType(int value) {
        this.value = value;
    }

    //  ● Presentation sets
    /** Returns an independent empty set, equivalent to None in C#. */
    public static EnumSet<DataColumnType> none() {
        return EnumSet.noneOf(DataColumnType.class);
    }
    /** Returns an independent set of every presentation flag. */
    public static EnumSet<DataColumnType> all() {
        return EnumSet.allOf(DataColumnType.class);
    }

    //  ● Numeric representation
    /** Returns the stable C# bit value. */
    public int value() {
        return value;
    }
    /** Combines the supplied flags into a mask. */
    public static int toMask(Set<DataColumnType> types) {
        int mask = 0;
        for (var type : types) {
            mask |= type.value;
        }
        return mask;
    }
    /** Decodes a mask and rejects any unknown bits. */
    public static EnumSet<DataColumnType> fromMask(int mask) {
        var result = none();
        for (var type : values()) {
            if ((mask & type.value) != 0) {
                result.add(type);
                mask &= ~type.value;
            }
        }
        if (mask != 0) {
            throw new IllegalArgumentException("Unknown column type bits: " + mask);
        }
        return result;
    }

    //  ● JSON names
    /** Writes C# flag names in ascending bit order. */
    static String format(EnumSet<DataColumnType> types) {
        var names = new StringJoiner(", ").setEmptyValue("None");
        types.forEach(type -> names.add(type.name()));
        return names.toString();
    }
    /** Parses named C# flags or a mask without changing the registered types. */
    static EnumSet<DataColumnType> parse(String text) {
        Integer mask = JsonFlags.mask(text);
        if (mask != null) {
            return DataColumnType.fromMask(mask);
        }
        var result = none();
        for (String part : text.split(",", -1)) {
            String name = part.strip();
            if (!name.equalsIgnoreCase("None")) {
                result.add(all().stream().filter(type -> type.name().equalsIgnoreCase(name))
                        .findFirst().orElseThrow(() -> new IllegalArgumentException("Unknown column type: " + name)));
            }
        }
        return result;
    }
}
