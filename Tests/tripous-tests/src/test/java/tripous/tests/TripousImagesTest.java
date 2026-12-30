/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.tests;

import org.junit.jupiter.api.Test;
import tripous.TripousImages;

import java.io.IOException;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** Exercises the public icon stream API independently of a UI toolkit. */
class TripousImagesTest {
    //  ● Resources
    /** Preserves the original spelling, including uppercase letters, spaces and parentheses. */
    @Test
    void opensPngResources() throws IOException {
        byte[] signature = {(byte) 0x89, 'P', 'N', 'G', 13, 10, 26, 10};
        for (String name : List.of("accept.png", "Tree_Expand.png", "change_password (2).png", "table_heatmap (2).png")) {
            try (var stream = TripousImages.open(name)) {
                assertNotNull(stream, name);
                assertArrayEquals(signature, stream.readNBytes(signature.length), name);
            }
            try (var dark = TripousImages.open(name, true)) {
                assertNotNull(dark, name);
                assertArrayEquals(signature, dark.readNBytes(signature.length), name);
            }
        }
    }
    /** Closing one stream leaves another caller's stream at its own position. */
    @Test
    void independentStreams() throws IOException {
        try (var second = TripousImages.open("user.png")) {
            assertNotNull(second);
            byte[] expected;
            try (var first = TripousImages.open("user.png")) {
                assertNotNull(first);
                expected = first.readAllBytes();
            }
            assertArrayEquals(expected, second.readAllBytes());
        }
    }
    /** Rejects paths, alternate casing, unrelated resources and absent files. */
    @Test
    void invalidNames() {
        assertNull(TripousImages.open(null));
        for (String name : List.of("", " ", "missing.png", "accept", "accept.PNG", "Accept.png",
                "tree_expand.png", "accept.png ", " accept.png", "accept.jpg", "./accept.png",
                "dark/accept.png", "../images/accept.png", "/accept.png", "images\\accept.png", "../TripousImages.class")) {
            assertNull(TripousImages.open(name), name);
            assertNull(TripousImages.open(name, true), name);
        }
    }
}
