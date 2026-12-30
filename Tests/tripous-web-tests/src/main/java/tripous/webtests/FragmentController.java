/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.webtests;

import java.util.Map;

import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import tripous.StartupInfo;
import tripous.web.IViewToStringConverter;
import tripous.web.WebController;

/** Exercises partial views independently of full-page MVC rendering. */
@RestController
public final class FragmentController extends WebController {
    //  ● Construction
    /** Receives the renderer registered by the host. */
    public FragmentController(IViewToStringConverter converter) {
        super(converter);
    }

    //  ● Views
    /** Returns only the HTML fragment, with an optional caption. */
    @GetMapping(value = "/fragment", produces = MediaType.TEXT_HTML_VALUE)
    public String fragment(@RequestParam(name = "caption", required = false) String caption) {
        var info = StartupInfo.resolve(false, true, false);
        return caption == null ? viewToString("partials/startup", info)
                : viewToString("partials/startup.jte", info, Map.of("caption", caption));
    }
}
