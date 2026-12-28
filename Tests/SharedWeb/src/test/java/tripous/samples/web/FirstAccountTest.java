/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.samples.web;

import java.sql.SQLException;
import java.util.HashMap;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.Test;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.StandardEnvironment;

import static org.junit.jupiter.api.Assertions.*;

/** Exercises the shared bootstrap callback with actual Spring properties. */
class FirstAccountTest {
    //  ● Bootstrap
    /** Skips incomplete settings and propagates setup failures so startup can retry. */
    @Test
    void configuredAccount() throws SQLException {
        var environment = new StandardEnvironment();
        var values = new HashMap<String, Object>();
        environment.getPropertySources().addFirst(new MapPropertySource("test", values));
        var setup = new FirstAccount(environment, "sample");
        values.put("sample.bootstrap.user-name", "owner");
        values.put("sample.bootstrap.full-name", "First Owner");
        values.put("sample.bootstrap.password", " ");
        setup.bootstrap((name, fullName, password) -> fail("Blank password reached the installer"));
        String secret = " " + UUID.randomUUID() + " ";
        values.put("sample.bootstrap.password", secret);
        var failure = new SQLException("Installation failed");
        assertSame(failure, assertThrows(SQLException.class, () -> setup.bootstrap((name, fullName, password) -> {
            throw failure;
        })));
        var calls = new AtomicInteger();
        setup.bootstrap((name, fullName, password) -> {
            calls.incrementAndGet();
            assertEquals("owner", name);
            assertEquals("First Owner", fullName);
            assertTrue(secret.equals(password));
        });
        assertEquals(1, calls.get());
    }
}
