/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous;

import java.io.InputStream;

/** Opens common PNG icons packaged with the Tripous core library. */
public final class TripousImages {
    //  ● Construction
    /** Prevents instantiation. */
    private TripousImages() {
    }

    //  ● Resources
    /**
     * Opens a fresh stream for an exact, case-sensitive PNG file name without a path.
     * Returns null for invalid or missing names. The caller closes the returned stream.
     */
    public static InputStream open(String fileName) {
        return open(fileName, false);
    }
    /** Opens the requested palette with the same file name restrictions and stream ownership. */
    public static InputStream open(String fileName, boolean dark) {
        if (fileName == null || !fileName.endsWith(".png")
                || fileName.indexOf('/') >= 0 || fileName.indexOf('\\') >= 0) {
            return null;
        }
        return TripousImages.class.getResourceAsStream((dark ? "images/dark/" : "images/") + fileName);
    }
}
