/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.time.LocalDate;
import java.time.LocalDateTime;

/** Provides default display formats for Java types. */
public final class Types {
    //  ● Construction
    /** Prevents instantiation. */
    private Types() {
    }

    //  ● Display formats
    /**
     * Returns "0" for integers and the current Tripous format for floating-point
     * numbers, decimals, dates and date-times. Null and other types return an empty string.
     */
    public static String getDefaultFormat(Class<?> type) {
        if (type == byte.class || type == Byte.class || type == short.class || type == Short.class
                || type == int.class || type == Integer.class || type == long.class || type == Long.class
                || type == BigInteger.class) {
            return "0";
        }
        if (type == float.class || type == Float.class || type == double.class || type == Double.class
                || type == BigDecimal.class) {
            return Sys.settings().numericFormat();
        }
        if (type == LocalDateTime.class) {
            return Sys.settings().dateTimeFormat();
        }
        if (type == LocalDate.class) {
            return Sys.settings().dateFormat();
        }
        return "";
    }
}
