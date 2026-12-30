/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.webdesk;

import tripous.Command;
import tripous.CommandPlace;
import tripous.Strings;
import tripous.remoteops.RemoteRequest;
import tripous.remoteops.RemoteResponse;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.Map;

/** Returns the navigation commands available to the current WebDesk user. */
@AjaxOperationAttribute("App.GetCommands")
public final class GetCommands extends AjaxOperation {
    //  ● Execution
    /** Filters command and target permissions while preserving registration order. */
    @Override
    public RemoteResponse execute(RemoteRequest request, AjaxOperationContext context) {
        var commands = new ArrayList<Map<String, Object>>();
        for (var def : WebDeskRegistry.commands()) {
            if (!new Command(def).canAccess(context.userContext())) {
                continue;
            }
            if (!Strings.isBlank(def.form()) && !WebDeskRegistry.canAccessForm(
                    WebDeskRegistry.findForm(def.form()), context.userContext().currentUser())) {
                continue;
            }
            var item = new LinkedHashMap<String, Object>();
            item.put("Name", def.name());
            item.put("Title", def.title());
            if (def.group() != null) {
                item.put("Group", def.group());
            }
            if (def.imageFileName() != null) {
                item.put("ImageFileName", def.imageFileName());
            }
            item.put("PlaceIn", CommandPlace.toMask(def.placeIn()));
            if (def.form() != null) {
                item.put("FormName", def.form());
            }
            item.put("DisplayMode", def.displayMode().name());
            commands.add(item);
        }
        var response = new RemoteResponse();
        response.setResult("Commands", commands);
        return response;
    }
}
