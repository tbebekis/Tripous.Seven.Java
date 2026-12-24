/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.desktop.fx;

/** Identifies the item page and the particular detail that issued a command. */
public class DetailGridCommandContext extends GridCommandContext {
    private final UiDetailTableInfo detailInfo;
    private final UiItemContext itemContext;

    //  ● Construction
    /** Captures the current grid instance so a delayed result cannot affect a replacement. */
    public DetailGridCommandContext(GridCommand command, UiDetailTableInfo detailInfo, UiItemContext itemContext) {
        super(command, detailInfo.grid(), detailInfo.table());
        this.detailInfo = detailInfo;
        this.itemContext = itemContext;
    }

    //  ● Properties
    /** Returns the detail metadata. */
    public UiDetailTableInfo detailInfo() {
        return detailInfo;
    }
    /** Returns the owning item context. */
    public UiItemContext itemContext() {
        return itemContext;
    }
}
