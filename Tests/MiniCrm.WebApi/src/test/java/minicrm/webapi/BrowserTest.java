/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package minicrm.webapi;

import java.util.List;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** Checks native launch arguments without opening a browser on the test machine. */
class BrowserTest {
    //  ● Browser commands
    /** Keeps the HTTPS URL as a single argument on each supported desktop. */
    @Test
    void nativeLaunchers() {
        String address = "https://localhost:9443/";
        assertEquals(List.of("xdg-open", address), AppHost.browserCommand("Linux", address));
        assertEquals(List.of("open", address), AppHost.browserCommand("Mac OS X", address));
        assertEquals(List.of("rundll32.exe", "url.dll,FileProtocolHandler", address),
                AppHost.browserCommand("Windows 11", address));
    }
}
