/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.data;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;
import org.junit.jupiter.api.parallel.Resources;
import tripous.Json;

import java.time.LocalDate;
import java.util.Locale;

import static org.junit.jupiter.api.Assertions.*;

/** Verifies the number series rules without reserving any database numbers. */
class CodeProviderEntryTest {
    private static final LocalDate date = LocalDate.of(2026, 5, 18);

    //  ● Reset periods
    /** Database IDs and JSON names agree with Tripous.Seven for C#. */
    @Test
    void resolvesStoredIds() {
        var periods = new ResetPeriod[]{ResetPeriod.None, ResetPeriod.Year, ResetPeriod.Semester,
                ResetPeriod.Quarter, ResetPeriod.Month, ResetPeriod.Week, ResetPeriod.Day};
        for (int i = 0; i < periods.length; i++) {
            assertEquals(i, periods[i].value());
            assertSame(periods[i], ResetPeriod.fromValue(i));
            assertEquals(periods[i], Json.deserialize(Json.serialize(periods[i]), ResetPeriod.class));
        }
        assertEquals("\"Month\"", Json.serialize(ResetPeriod.Month));
        assertThrows(IllegalArgumentException.class, () -> ResetPeriod.fromValue(-1));
        assertThrows(IllegalArgumentException.class, () -> ResetPeriod.fromValue(7));
    }
    /** Markers include the full year even when the code uses only two digits. */
    @Test
    void returnsPeriodMarkers() {
        String[] markers = {"", "2026", "2026-S1", "2026-Q2", "2026-05", "2026-W21", "2026-05-18"};
        for (var period : ResetPeriod.values()) {
            var entry = new CodeProviderEntry("{YY}-{S}-{Q}-{MM}-{WW}-{DD}-{X}", period);
            assertEquals(markers[period.value()], entry.getResetValue(date));
            assertEquals("26-S1-Q2-05-W21-18-1", entry.format(date, 1));
        }
    }
    /** Every quarter and semester changes on its first calendar day. */
    @Test
    void followsCalendarBoundaries() {
        var quarter = new CodeProviderEntry("{YYYY}{Q}{X}", ResetPeriod.Quarter);
        var semester = new CodeProviderEntry("{YYYY}{S}{X}", ResetPeriod.Semester);
        for (int i = 1; i <= 4; i++) {
            var first = LocalDate.of(2026, 1, 1).plusMonths(3L * (i - 1));
            var last = first.plusMonths(3).minusDays(1);
            assertEquals("2026-Q" + i, quarter.getResetValue(first));
            assertEquals("2026-Q" + i, quarter.getResetValue(last));
            assertEquals(i <= 2 ? "2026S11" : "2026S21", semester.format(first, 1));
            assertEquals(semester.getResetValue(first), semester.getResetValue(last));
        }
        var daily = new CodeProviderEntry("{YYYY}{MM}{DD}-{XX}", ResetPeriod.Day);
        var leap = LocalDate.of(2024, 2, 29);
        assertEquals("2024-02-29", daily.getResetValue(leap));
        assertEquals("20240301-02", daily.format(leap.plusDays(1), 2));
    }
    /** Both year tokens follow the ISO week-year only for weekly resets. */
    @Test
    void usesIsoWeekYearAcrossNewYear() {
        var entry = new CodeProviderEntry("PAY-{YYYY}-{WW}-{XXXX}", ResetPeriod.Week);
        var monday = LocalDate.of(2018, 12, 31);
        assertEquals("2019-W01", entry.getResetValue(monday));
        assertEquals(entry.getResetValue(monday), entry.getResetValue(monday.plusDays(1)));
        assertEquals("PAY-2019-W01-0001", entry.format(monday, 1));
        var friday = LocalDate.of(2021, 1, 1);
        String pattern = "{YYYY}/{YY}/{WW}/{MM}/{DD}/{X}";
        var weekly = new CodeProviderEntry(pattern, ResetPeriod.Week);
        assertEquals("2020-W53", weekly.getResetValue(friday));
        assertEquals("2020/20/W53/01/01/9", weekly.format(friday, 9));
        assertEquals("2021-W01", weekly.getResetValue(friday.plusDays(3)));
        assertEquals("2021/21/W53/01/01/9", new CodeProviderEntry(pattern, ResetPeriod.Year).format(friday, 9));
    }

    //  ● Formatting
    /** Numeric groups share a padded value and literal X characters consume no positions. */
    @Test
    void distributesOneNumberAcrossGroups() {
        String pattern = "SO-{YYYY}-{XXX}-{XXX}";
        var entry = new CodeProviderEntry(pattern, ResetPeriod.Year);
        assertEquals(pattern, entry.pattern());
        assertEquals(ResetPeriod.Year, entry.resetPeriod());
        assertEquals(6, entry.numericDigits());
        assertEquals("SO-2026-000-123", entry.format(date, 123));
        assertEquals("SO-2026-999-999", entry.format(date, 999999));
        assertThrows(IllegalArgumentException.class, () -> entry.format(date, 1000000));
        assertThrows(IllegalArgumentException.class, () -> entry.format(date, 0));
        assertThrows(IllegalArgumentException.class, () -> entry.format(date, -1));
        assertEquals(" X-0123/X ", new CodeProviderEntry(" X-{XX}{XX}/X ", ResetPeriod.None).format(date, 123));
        assertEquals("2147483647", new CodeProviderEntry("{XXXXXXXXXX}", ResetPeriod.None).format(date, Integer.MAX_VALUE));
    }
    /** Locale-specific calendar and number settings cannot alter stored codes. */
    @Test
    @ResourceLock(Resources.LOCALE)
    void usesAsciiDigits() {
        var original = Locale.getDefault(Locale.Category.FORMAT);
        try {
            Locale.setDefault(Locale.Category.FORMAT, Locale.forLanguageTag("ar-EG"));
            var entry = new CodeProviderEntry("{YYYY}-{YY}-{MM}-{DD}-{XXXX}", ResetPeriod.Day);
            assertEquals("0007-07-02-03-0012", entry.format(LocalDate.of(7, 2, 3), 12));
            assertEquals("2026-05-18", entry.getResetValue(date));
        } finally {
            Locale.setDefault(Locale.Category.FORMAT, original);
        }
    }

    //  ● Validation
    /** Rejects missing digits, malformed braces and unknown or mixed-case tokens. */
    @Test
    void rejectsMalformedPatterns() {
        for (String pattern : new String[]{null, "", "  ", "SO-XXXX", "{YYYY}", "{X}{UNKNOWN}", "{XXX",
                "{X}}", "}{X}", "{X}{}", "{X}{{MM}}", "{X}{xx}", "{X}{XY}", "{X}{mm}"}) {
            assertThrows(IllegalArgumentException.class, () -> new CodeProviderEntry(pattern, ResetPeriod.None), pattern);
        }
    }
    /** The pattern must identify each reset period even if other date tokens are present. */
    @Test
    void requiresPeriodComponents() {
        for (var period : ResetPeriod.values()) {
            if (period != ResetPeriod.None) {
                assertThrows(IllegalArgumentException.class,
                        () -> new CodeProviderEntry("{MM}{DD}{Q}{S}{WW}{X}", period));
            }
        }
        for (var period : new ResetPeriod[]{ResetPeriod.Semester, ResetPeriod.Quarter, ResetPeriod.Month,
                ResetPeriod.Week, ResetPeriod.Day}) {
            assertThrows(IllegalArgumentException.class, () -> new CodeProviderEntry("{YYYY}-{XXX}", period));
        }
        assertThrows(IllegalArgumentException.class, () -> new CodeProviderEntry("{YY}{MM}{X}", ResetPeriod.Day));
        assertThrows(IllegalArgumentException.class, () -> new CodeProviderEntry("{YY}{DD}{X}", ResetPeriod.Day));
    }

    //  ● Registration
    /** A provider has a unique name and retains its configuration across repeated registrations. */
    @Test
    void registersAndReusesDefinitions() {
        var provider = DataRegistry.addCodeProvider("Registry.Orders");
        try {
            provider.setTitleKey("Order codes");
            assertSame(provider, DataRegistry.codeProviders().get("registry.orders"));
            assertThrows(IllegalStateException.class, () -> DataRegistry.addCodeProvider("REGISTRY.ORDERS"));
            var existing = DataRegistry.addOrUpdateCodeProvider("REGISTRY.ORDERS");
            assertSame(provider, existing);
            assertEquals("Registry.Orders", existing.name());
            assertEquals("Order codes", existing.titleKey());
        } finally {
            DataRegistry.codeProviders().remove(provider);
        }
        for (String name : new String[]{null, "", " "}) {
            assertThrows(IllegalArgumentException.class, () -> DataRegistry.addCodeProvider(name));
            assertThrows(IllegalArgumentException.class, () -> DataRegistry.addOrUpdateCodeProvider(name));
        }
    }
    /** A missing provider is created with the descriptor defaults and copies independently. */
    @Test
    void copiesNamedProviders() {
        assertThrows(IllegalStateException.class, new CodeProviderDef()::checkDescriptor);
        var provider = DataRegistry.addOrUpdateCodeProvider("Registry.Invoices");
        try {
            provider.setTitleKey("Invoice codes");
            var loaded = Json.deserialize(Json.serialize(provider), CodeProviderDef.class);
            loaded.checkDescriptor();
            assertEquals(provider.name(), loaded.name());
            assertEquals(provider.titleKey(), loaded.titleKey());
            var copy = loaded.clone();
            assertInstanceOf(CodeProviderDef.class, copy);
            assertEquals(provider.name(), copy.name());
            copy.setTitleKey("Another title");
            assertEquals("Invoice codes", loaded.titleKey());
        } finally {
            DataRegistry.codeProviders().remove(provider);
        }
    }
}
