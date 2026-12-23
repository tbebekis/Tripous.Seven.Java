/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.data;

import tripous.UserLevel;

import java.util.EnumSet;
import java.util.function.IntFunction;

/** Decodes C# flag properties represented by strings in the data descriptors. */
final class JsonFlags {
    //  ● Construction
    /** Prevents instantiation. */
    private JsonFlags() {
    }

    //  ● Flag input
    /** Recognizes only complete decimal masks, leaving names and combinations to the caller. */
    static Integer mask(String value) {
        String text = value == null ? "" : value.strip();
        return text.matches("[+-]?[0-9]+") ? Integer.valueOf(text) : null;
    }
    /** Resolves a mask or all of the named flags before the caller changes a descriptor. */
    static <T extends Enum<T>> EnumSet<T> parse(Class<T> type, String value, IntFunction<EnumSet<T>> fromMask) {
        Integer number = mask(value);
        if (number != null) {
            return fromMask.apply(number);
        }
        var flags = EnumSet.noneOf(type);
        if (value != null && !value.equalsIgnoreCase("None")) {
            var known = EnumSet.allOf(type);
            for (String part : value.split(",", -1)) {
                String name = part.strip();
                flags.add(known.stream().filter(flag -> flag.name().equalsIgnoreCase(name))
                        .findFirst().orElseThrow(() -> new IllegalArgumentException("Unknown " + type.getSimpleName() + ": " + name)));
            }
        }
        return flags;
    }
    /** Reads the security requirements shared by data descriptors. */
    static EnumSet<UserLevel> securityLevel(String value) {
        return parse(UserLevel.class, value, UserLevel::fromMask);
    }
}
