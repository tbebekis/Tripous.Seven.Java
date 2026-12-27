/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.samples.web;

import tripous.JsonProperty;

/** Protected credentials and remaining access lifetime in seconds. */
public record TokenResponse(@JsonProperty("AccessToken") String accessToken,
                            @JsonProperty("RefreshToken") String refreshToken,
                            @JsonProperty("ExpiresIn") int expiresIn) {
    //  ● Diagnostics
    /** Keeps both credentials out of diagnostic text. */
    @Override
    public String toString() {
        return "TokenResponse[expiresIn=" + expiresIn + "]";
    }
}
