/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.desktop.fx;

import javafx.scene.layout.BorderPane;
import tripous.data.ItemFactBoxContext;

/** Base for a FactBox that renders a provider result for the current work row. */
public class ItemFactBoxControl extends BorderPane {
    private ItemFactBoxContext context;
    private Object data;

    //  ● Construction
    /** Creates an empty FactBox that can be hosted in a tab. */
    public ItemFactBoxControl() {
        getStyleClass().add("item-fact-box");
        setMinSize(0, 0);
    }

    //  ● Binding
    /** Records the current context and value. Subclasses replace their content on every bind. */
    public void bindFactBox(ItemFactBoxContext context, Object data) {
        this.context = context;
        this.data = data;
    }
    /** Accepts the decoded data of a remote packet without exposing a JSON library type. */
    public void bindRemoteFactBox(ItemFactBoxContext context, Object data) {
        bindFactBox(context, data);
    }
    /** Returns the displayed content as plain text without modifying the system clipboard. */
    public String getClipboardText() {
        return FactBoxText.formatControl(this);
    }

    //  ● Properties
    /** Returns the context of the latest binding. */
    public ItemFactBoxContext context() {
        return context;
    }
    /** Returns the value currently presented by this control. */
    public Object data() {
        return data;
    }
}
