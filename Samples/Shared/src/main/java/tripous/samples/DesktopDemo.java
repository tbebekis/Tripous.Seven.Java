/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.samples;

import java.io.IOException;
import java.net.URISyntaxException;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.util.Map;

import tripous.Json;

/** Recognizes a published desktop demo independently of the working directory. */
public final class DesktopDemo {
    //  ● Construction
    /** Prevents instantiation. */
    private DesktopDemo() {
    }

    //  ● Startup
    /** Reads the marker beside the jpackage launcher or the application JAR. */
    public static boolean isEnabled(Class<?> application) throws IOException {
        String launcher = System.getProperty("jpackage.app-path");
        Path executable;
        if (launcher != null && !launcher.isBlank()) {
            executable = Path.of(launcher);
        } else {
            var source = application.getProtectionDomain().getCodeSource();
            if (source == null || !"file".equals(source.getLocation().getProtocol())) {
                return false;
            }
            try {
                executable = Path.of(source.getLocation().toURI());
            } catch (URISyntaxException failure) {
                throw new IOException("Invalid application location.", failure);
            }
            if (Files.isDirectory(executable)) {
                return false;
            }
        }
        String text;
        try {
            text = Files.readString(executable.resolveSibling("desktop-demo.json"));
        } catch (NoSuchFileException missing) {
            return false;
        }
        try {
            Object root = Json.deserialize(text, Object.class);
            if (!(root instanceof Map<?, ?> settings)) {
                throw new IOException("Expected an object in desktop-demo.json.");
            }
            if (!settings.containsKey("DesktopDemo")) {
                return false;
            }
            if (!(settings.get("DesktopDemo") instanceof Map<?, ?> demo)) {
                throw new IOException("Expected a DesktopDemo object in desktop-demo.json.");
            }
            return Boolean.TRUE.equals(demo.get("Enabled"));
        } catch (RuntimeException failure) {
            throw new IOException("Cannot read desktop-demo.json.", failure);
        }
    }
}
