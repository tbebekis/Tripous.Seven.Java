/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.webdesk;

/** Uses the form definition as the model of its configured partial view. */
public class StandardWebFormProvider extends WebFormProvider {
    //  ● Construction
    /** Creates a reusable provider without request state. */
    public StandardWebFormProvider() {
    }

    //  ● Rendering
    /** Renders the form through the current host's converter. */
    @Override
    protected String getHtml(WebFormProviderContext context) {
        return context.viewToStringConverter().viewToString(context.form().viewName(), context.form());
    }
}
