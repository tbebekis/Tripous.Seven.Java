/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.desktop.fx;

import java.util.Map;
import java.util.Objects;

import javafx.geometry.Insets;
import javafx.scene.layout.VBox;
import tripous.Json;
import tripous.Texts;
import tripous.data.ItemFactBoxContext;

/** Displays the item summary alone or together with the standard module structure. */
public class ItemInfoFactBoxControl extends ItemStructureFactBoxControl {
    //  ● Construction
    /** Creates an empty item summary. */
    public ItemInfoFactBoxControl() {
        getStyleClass().add("item-info-fact-box");
    }

    //  ● Binding
    /** Preserves plain provider dictionaries and converts combined remote summaries. */
    @Override
    public void bindRemoteFactBox(ItemFactBoxContext context, Object data) {
        if (data instanceof Map<?, ?> map && map.get("ItemInfo") instanceof Map<?, ?>) {
            data = Json.deserialize(Json.serialize(data), ItemStandardInfoFactBoxData.class);
        }
        bindFactBox(context, data);
    }
    /** Renders the current item before the optional structure section. */
    @Override
    protected void render(VBox panel, Object data) {
        if (data instanceof ItemStandardInfoFactBoxData standard) {
            addItemInfo(panel, standard.itemInfo());
            if (standard.structure() != null) {
                var lblStructure = createText(Texts.L("Structure"), true);
                lblStructure.setStyle(lblStructure.getStyle() + "-fx-font-size: 15px;");
                VBox.setMargin(lblStructure, new Insets(8, 0, 0, 0));
                panel.getChildren().add(lblStructure);
                addStructureInfo(panel, standard.structure());
            }
        } else if (data instanceof Map<?, ?> values) {
            addItemInfo(panel, values);
        }
    }
    /** Keeps the provider's label order and displays null values as empty strings. */
    protected void addItemInfo(VBox panel, Map<?, ?> values) {
        values.forEach((name, value) -> addRow(panel, Objects.toString(name, ""), value));
    }
}
