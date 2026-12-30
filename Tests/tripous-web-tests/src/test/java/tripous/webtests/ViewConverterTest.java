/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.webtests;

import java.util.Map;

import gg.jte.ContentType;
import gg.jte.TemplateEngine;
import org.junit.jupiter.api.Test;
import tripous.StartupInfo;
import tripous.web.JteViewToStringConverter;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Exercises the precompiled renderer without an active servlet request. */
class ViewConverterTest {
    private final JteViewToStringConverter converter =
            new JteViewToStringConverter(TemplateEngine.createPrecompiled(ContentType.Html));

    //  ● Views
    /** Missing and blank names fail before any output is returned. */
    @Test
    void rejectsUnknownViews() {
        assertThrows(IllegalArgumentException.class, () -> converter.viewToString(null, null));
        assertThrows(IllegalArgumentException.class, () -> converter.viewToString("  ", null));
        var error = assertThrows(IllegalStateException.class, () -> converter.viewToString("missing", null));
        assertTrue(error.getMessage().contains("missing"));
    }
    /** Reserved parameters belong to the renderer and extra parameters stay local to each render. */
    @Test
    void isolatesViewData() {
        var info = StartupInfo.resolve(false, true, false);
        var html = converter.viewToString("partials/startup", info,
                Map.of("caption", "Custom", "contextPath", "/other", "model", "wrong"));
        assertTrue(html.contains("src=\"/images/toolbar/find.png\""));
        assertTrue(html.contains("Custom <strong>RequiresLogin</strong>"));
        assertTrue(converter.viewToString("partials/startup", info).contains("Startup <strong>"));
    }
}
