/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.webdesk;

import tripous.Strings;

import java.util.Objects;
import java.util.concurrent.ConcurrentSkipListMap;

/** Routes form requests to shared providers registered during application startup. */
public final class WebFormProviders {
    private static final ConcurrentSkipListMap<String, WebFormProvider> providers =
            new ConcurrentSkipListMap<>(String.CASE_INSENSITIVE_ORDER);
    private static final StandardWebFormProvider standardProvider = new StandardWebFormProvider();

    //  ● Construction
    /** Prevents instantiation. */
    private WebFormProviders() {
    }

    //  ● Providers
    /** Reports whether a custom provider can render the named form without a template. */
    static boolean hasCustomProvider(String name) {
        return providers.containsKey(name);
    }
    /** Registers one reusable provider per form, rejecting blank and duplicate names. */
    public static void register(WebFormProvider provider) {
        String name = Objects.requireNonNull(provider, "provider").name();
        if (Strings.isBlank(name)) {
            throw new IllegalArgumentException("A provider must specify a web form name.");
        }
        if (providers.putIfAbsent(name, provider) != null) {
            throw new IllegalStateException("A provider for web form '" + name + "' is already registered.");
        }
    }
    /** Uses the standard renderer when no provider is registered for the form. */
    public static WebFormProviderPacket execute(WebFormProviderContext context) {
        Objects.requireNonNull(context, "context");
        return providers.getOrDefault(context.form().name(), standardProvider).execute(context);
    }
}
