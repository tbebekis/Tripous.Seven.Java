/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.web;

import java.io.IOException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import tripous.TripousImages;

/** Serves the two palettes of toolbar PNGs bundled with Tripous. */
@RestController
@RequestMapping("/images/toolbar")
public final class TripousImageEndpoints {
    //  ● Resources
    /** Computes a strong validator from the exact representation sent to the browser. */
    private static String entityTag(byte[] bytes) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException(ex);
        }
    }
    /** Lets Spring MVC evaluate conditional requests against the content validator. */
    private static ResponseEntity<byte[]> image(String fileName, boolean dark) throws IOException {
        try (var stream = TripousImages.open(fileName, dark)) {
            if (stream == null) {
                return ResponseEntity.notFound().build();
            }
            byte[] bytes = stream.readAllBytes();
            return ResponseEntity.ok().contentType(MediaType.IMAGE_PNG)
                    .header(HttpHeaders.CACHE_CONTROL, "public, max-age=0, must-revalidate")
                    .eTag(entityTag(bytes)).body(bytes);
        }
    }

    //  ● Toolbar
    /** Returns the requested light toolbar icon. */
    @GetMapping("/{fileName}")
    public ResponseEntity<byte[]> light(@PathVariable("fileName") String fileName) throws IOException {
        return image(fileName, false);
    }
    /** Returns the requested dark toolbar icon. */
    @GetMapping("/dark/{fileName}")
    public ResponseEntity<byte[]> dark(@PathVariable("fileName") String fileName) throws IOException {
        return image(fileName, true);
    }
}
