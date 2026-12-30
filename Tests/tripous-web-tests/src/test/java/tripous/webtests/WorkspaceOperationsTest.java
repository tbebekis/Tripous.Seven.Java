/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.webtests;

import java.util.EnumSet;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import tripous.AppUser;
import tripous.CommandDef;
import tripous.CommandDisplayMode;
import tripous.CommandPlace;
import tripous.UserContext;
import tripous.UserLevel;
import tripous.data.DataRegistry;
import tripous.remoteops.RemoteRequest;
import tripous.webdesk.AjaxOperationContext;
import tripous.webdesk.AjaxOperations;
import tripous.webdesk.GetWebForm;
import tripous.webdesk.WebDeskRegistry;
import tripous.webdesk.WebFormDef;
import tripous.webdesk.WebFormProviderPacket;

import static org.junit.jupiter.api.Assertions.*;

/** Verifies the standard workspace policy independently of HTTP and template rendering. */
class WorkspaceOperationsTest {
    private final AjaxOperations operations = new AjaxOperations();

    //  ● Fixture
    /** Makes a browser request with an optional form parameter. */
    private static RemoteRequest request(String operation, Object formName) {
        var request = new RemoteRequest();
        request.setOperationName(operation);
        request.setParam("WebFormName", formName);
        return request;
    }
    /** Renders the template and model names so the provider path is observable. */
    private static AjaxOperationContext context(UserLevel level) {
        var controller = new FragmentController((view, model, data) -> view + ":" + ((WebFormDef) model).name());
        return new AjaxOperationContext(controller, new UserContext(AppUser.builder().userLevel(level).build()));
    }
    /** Lists the visible names in the order sent to the browser. */
    private List<?> names(String key, UserLevel level) throws Exception {
        var response = operations.execute(request("App.Get" + key, null), context(level));
        var entries = (List<?>) response.toJsonObject().get(key);
        return entries.stream().map(entry -> ((Map<?, ?>) entry).get("Name")).toList();
    }
    /** Adds a command whose permissions can differ from its form's. */
    private static CommandDef command(String name, String target) {
        var command = new CommandDef().setForm(target);
        command.setName(name);
        WebDeskRegistry.commands().add(command);
        return command;
    }
    /** Leaves the shared registries empty for other startup scenarios. */
    @AfterEach
    void reset() {
        WebDeskRegistry.commands().clear();
        WebDeskRegistry.forms().clear();
    }

    //  ● Registration
    /** A conflict on a later workspace operation must not install either list operation. */
    @Test
    void registersOnlyWhenRequested() throws Exception {
        var user = context(UserLevel.User);
        assertNull(operations.execute(request("App.GetCommands", null), user));
        operations.register(GetWebForm.class);
        assertThrows(IllegalStateException.class, operations::registerStandard);
        assertNull(operations.execute(request("App.GetCommands", null), user));
        assertNull(operations.execute(request("App.GetWebForms", null), user));
        assertThrows(SecurityException.class, () -> operations.execute(request("App.GetWebForm", "Missing"), user));
    }

    //  ● Access
    /** Checks module permissions even when the form and command themselves are unrestricted. */
    @Test
    void appliesModuleAccessToAllThreeOperations() throws Exception {
        operations.registerStandard();
        var module = DataRegistry.addModule("WorkspaceStock").setSecurityLevel(UserLevel.Admin);
        try {
            WebDeskRegistry.addForm("Stock").setModule("workspacestock");
            WebDeskRegistry.addForm("MissingModule");
            WebDeskRegistry.addForm("Help").setCustom(true).setViewName("help");
            WebDeskRegistry.addFormCommands();
            for (String key : List.of("Commands", "WebForms")) {
                assertEquals(List.of("Help"), names(key, UserLevel.User));
                assertEquals(List.of("Stock", "Help"), names(key, UserLevel.Admin));
            }
            var open = request("app.getwebform", "STOCK");
            assertThrows(SecurityException.class, () -> operations.execute(open, context(UserLevel.User)));
            var admin = context(UserLevel.Admin);
            assertThrows(SecurityException.class, () -> operations.execute(request("App.GetWebForm", "MissingModule"), admin));
            var packet = (WebFormProviderPacket) operations.execute(open, admin).findResult("Form");
            assertEquals("WebDataForm:Stock", packet.html());
            assertEquals("DEFAULT", packet.selectList().getFirst().name());
        } finally {
            DataRegistry.modules().remove(module);
        }
    }
    /** Checks command permissions separately from form visibility, including standalone commands. */
    @Test
    void filtersCommandsAndProjectsFlags() throws Exception {
        operations.registerStandard();
        WebDeskRegistry.addForm("Reports").setCustom(true).setSecurityLevel(UserLevel.Admin);
        WebDeskRegistry.addForm("Contact").setCustom(true);
        command("Print", "Reports");
        command("Edit", "Contact").setSecurityLevel(UserLevel.Admin);
        command("About", null);
        command("Broken", "Missing");
        command("View", "contact").setDisplayMode(CommandDisplayMode.Dialog)
                .setPlaceIn(EnumSet.of(CommandPlace.ToolBar, CommandPlace.TreeView));
        assertEquals(List.of("Contact"), names("WebForms", UserLevel.User));
        assertEquals(List.of("About", "View"), names("Commands", UserLevel.User));
        assertEquals(List.of("Print", "Edit", "About", "View"), names("Commands", UserLevel.Admin));
        var result = operations.execute(request("App.GetCommands", null), context(UserLevel.User));
        var commands = (List<?>) result.toJsonObject().get("Commands");
        assertFalse(((Map<?, ?>) commands.getFirst()).containsKey("FormName"));
        var view = (Map<?, ?>) commands.getLast();
        assertEquals(6, view.get("PlaceIn"));
        assertEquals("Dialog", view.get("DisplayMode"));
        assertEquals("contact", view.get("FormName"));
    }
    /** Denies malformed and inaccessible targets before calling the renderer. */
    @Test
    void rejectsInvalidFormNames() {
        operations.registerStandard();
        WebDeskRegistry.addForm("Private").setCustom(true).setSecurityLevel(UserLevel.Admin);
        var controller = new FragmentController((view, model, data) -> fail("Unauthorized render"));
        var user = new AjaxOperationContext(controller, context(UserLevel.User).userContext());
        for (Object name : new Object[]{null, 42, " ", "Unknown", "private"}) {
            assertThrows(SecurityException.class, () -> operations.execute(request("App.GetWebForm", name), user));
        }
    }
}
