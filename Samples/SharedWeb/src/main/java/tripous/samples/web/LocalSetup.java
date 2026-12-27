/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.samples.web;

import java.net.InetAddress;

import jakarta.servlet.http.HttpServletRequest;

/** Limits installation to direct HTTPS requests on the host. */
public final class LocalSetup {
    //  ● Private methods
    /** Accepts numeric IPv4, IPv6 and mapped loopback addresses without DNS lookups. */
    private static boolean isLoopback(String address) {
        try {
            return address != null && InetAddress.ofLiteral(address).isLoopbackAddress();
        } catch (IllegalArgumentException invalidAddress) {
            return false;
        }
    }

    //  ● Construction
    /** Prevents instantiation. */
    private LocalSetup() {
    }

    //  ● Access
    /** Checks both socket endpoints and the host parsed by the servlet container. */
    public static boolean isAllowed(HttpServletRequest request) {
        String host = request.getServerName();
        return request.isSecure() && isLoopback(request.getLocalAddr()) && isLoopback(request.getRemoteAddr())
                && ("localhost".equalsIgnoreCase(host) || isLoopback(host))
                && request.getHeader("Forwarded") == null
                && request.getHeader("X-Forwarded-For") == null
                && request.getHeader("X-Forwarded-Host") == null
                && request.getHeader("X-Forwarded-Proto") == null;
    }
}
