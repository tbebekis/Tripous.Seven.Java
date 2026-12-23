/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.tests;

import org.junit.jupiter.api.Test;
import tripous.Sys;
import tripous.Types;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.Month;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** Verifies the display formats returned by the public type helper. */
class TypesTest {
    //  ● Display formats
    /** Includes boxed integers and unsigned BIGINT values represented by BigInteger. */
    @Test
    void formatsIntegersWithoutDecimals() {
        for (Class<?> type : List.of(byte.class, Byte.class, short.class, Short.class, int.class,
                Integer.class, long.class, Long.class, BigInteger.class)) {
            assertEquals("0", Types.getDefaultFormat(type), type.getName());
        }
    }
    /** Reads each configured format again after settings change. */
    @Test
    void followsCurrentSettings() {
        var settings = Sys.settings();
        String numeric = settings.numericFormat();
        String date = settings.dateFormat();
        String dateTime = settings.dateTimeFormat();
        try {
            assertEquals(numeric, Types.getDefaultFormat(BigDecimal.class));
            assertEquals(date, Types.getDefaultFormat(LocalDate.class));
            assertEquals(dateTime, Types.getDefaultFormat(LocalDateTime.class));
            settings.setNumericFormat("N5");
            settings.setDateFormat("dd/MM/yyyy");
            settings.setDateTimeFormat("dd/MM/yyyy HH:mm:ss");
            for (Class<?> type : List.of(float.class, Float.class, double.class, Double.class, BigDecimal.class)) {
                assertEquals("N5", Types.getDefaultFormat(type), type.getName());
            }
            assertEquals("dd/MM/yyyy", Types.getDefaultFormat(LocalDate.class));
            assertEquals("dd/MM/yyyy HH:mm:ss", Types.getDefaultFormat(LocalDateTime.class));
        } finally {
            settings.setNumericFormat(numeric);
            settings.setDateFormat(date);
            settings.setDateTimeFormat(dateTime);
        }
    }
    /** Leaves null, enums and other unsupported types unformatted. */
    @Test
    void returnsEmptyFormatForOtherTypes() {
        assertEquals("", Types.getDefaultFormat(null));
        for (Class<?> type : List.of(Month.class, boolean.class, Boolean.class, char.class,
                Character.class, String.class, Number.class, Object.class)) {
            assertEquals("", Types.getDefaultFormat(type), type.getName());
        }
    }
}
