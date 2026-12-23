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

import static org.junit.jupiter.api.Assertions.*;

/** Verifies the public identity model and its stored database identifiers. */
class UserContextTest {
    //  ● User levels
    /** Only the seven stable identifiers represent levels, including zero for None. */
    @Test
    void roundTripsDatabaseLevels() {
        int[] ids = {0, 1, 2, 4, 8, 256, 4096};
        assertEquals(ids.length, UserLevel.values().length);
        for (var level : UserLevel.values()) {
            assertEquals(ids[level.ordinal()], level.value());
            assertSame(level, UserLevel.fromValue(level.value()));
        }
        for (int id : new int[]{3, 6, 20, 260, 4100, -1}) {
            assertThrows(IllegalArgumentException.class, () -> UserLevel.fromValue(id));
        }
    }
    /** Each profile keeps exactly one level even when the builder is reused. */
    @Test
    void isolatesPrivileges() {
        var builder = AppUser.builder().userLevel(UserLevel.Admin);
        var admin = builder.build();
        var god = builder.userLevel(UserLevel.God).build();
        assertEquals(UserLevel.Admin, admin.userLevel());
        assertTrue(admin.isAdmin());
        assertFalse(admin.isGod());
        assertTrue(god.isGod());
        assertFalse(god.isAdmin());
        assertEquals(UserLevel.None, AppUser.builder().build().userLevel());
        assertThrows(NullPointerException.class, () -> builder.userLevel(null));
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
