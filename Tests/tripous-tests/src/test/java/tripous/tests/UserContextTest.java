/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.tests;

import org.junit.jupiter.api.Test;
import tripous.AppUser;
import tripous.UserContext;
import tripous.UserLevel;

import java.time.Instant;
import java.util.EnumSet;

import static org.junit.jupiter.api.Assertions.*;

/** Verifies the public identity model and its stored C# flag values. */
class UserContextTest {
    //  ● User levels
    /** Preserves every combination of known flags and rejects unknown bits. */
    @Test
    void roundTripsDatabaseLevels() {
        assertEquals(0, UserLevel.None.value());
        assertTrue(UserLevel.fromMask(0).isEmpty());
        assertEquals(0, UserLevel.toMask(EnumSet.of(UserLevel.None)));
        var flags = new UserLevel[] { UserLevel.Guest, UserLevel.User, UserLevel.Admin,
                UserLevel.ClientApp, UserLevel.Service, UserLevel.God };
        int[] bits = { 1, 2, 4, 8, 256, 4096 };
        for (int combination = 0; combination < 64; combination++) {
            var levels = EnumSet.noneOf(UserLevel.class);
            int mask = 0;
            for (int i = 0; i < flags.length; i++) {
                if ((combination & (1 << i)) != 0) {
                    levels.add(flags[i]);
                    mask |= bits[i];
                }
            }
            assertEquals(mask, UserLevel.toMask(levels));
            assertEquals(levels, UserLevel.fromMask(mask));
        }
        assertThrows(IllegalArgumentException.class, () -> UserLevel.fromMask(20));
        assertThrows(IllegalArgumentException.class, () -> UserLevel.fromMask(-1));
    }
    /** Keeps privilege flags independent of changes to input and returned sets. */
    @Test
    void isolatesPrivileges() {
        var levels = EnumSet.of(UserLevel.None, UserLevel.Admin, UserLevel.Service);
        var builder = AppUser.builder().userLevel(levels);
        levels.clear();
        var admin = builder.build();
        var god = builder.userLevel(EnumSet.of(UserLevel.God)).build();
        admin.userLevel().clear();
        assertEquals(EnumSet.of(UserLevel.Admin, UserLevel.Service), admin.userLevel());
        assertTrue(admin.isAdmin());
        assertFalse(admin.isGod());
        assertTrue(god.isGod());
        assertFalse(god.isAdmin());
        assertTrue(AppUser.builder().build().userLevel().isEmpty());
    }

    //  ● Request identity
    /** Keeps account details and custom properties with the user across requests. */
    @Test
    void sharesUserAcrossIndependentContexts() {
        var login = Instant.parse("2026-01-02T03:04:05Z");
        var user = AppUser.builder().id("42").userName("alex").fullName("Alex Smith")
                .email("alex@example.org").phone("123").lastLoginAt(login).isActive(true)
                .cultureCode("el-GR").languageCode("el").remarks("Example").build();
        var context = new UserContext(user, "A", "session");
        assertSame(user, context.currentUser());
        assertEquals("A", context.companyId());
        assertEquals("session", context.sessionId());
        assertEquals("42", user.id());
        assertEquals("alex", user.userName());
        assertEquals("Alex Smith", user.fullName());
        assertEquals("alex@example.org", user.email());
        assertEquals("123", user.phone());
        assertEquals(login, user.lastLoginAt());
        assertTrue(user.isActive());
        assertEquals("el-GR", user.cultureCode());
        assertEquals("el", user.languageCode());
        assertEquals("Example", user.remarks());
        user.properties().put("Theme", "Dark");
        var other = new UserContext(user, "B");
        assertEquals("Dark", other.currentUser().properties().get("Theme"));
        assertEquals("B", other.companyId());
        assertNull(other.sessionId());
        assertNull(new UserContext(user).companyId());
        assertTrue(AppUser.builder().build().properties().isEmpty());
    }
}
