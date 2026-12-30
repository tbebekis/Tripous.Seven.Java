/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.webtests;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.stream.IntStream;

import gg.jte.ContentType;
import gg.jte.TemplateEngine;
import org.junit.jupiter.api.Test;
import tripous.AppUser;
import tripous.Json;
import tripous.UserContext;
import tripous.data.BoolOp;
import tripous.data.ConditionOp;
import tripous.data.DataFieldType;
import tripous.data.DataRegistry;
import tripous.remoteops.RemoteResponse;
import tripous.web.JteViewToStringConverter;
import tripous.webdesk.StandardWebFormProvider;
import tripous.webdesk.WebFormDef;
import tripous.webdesk.WebFormProvider;
import tripous.webdesk.WebFormProviderAttribute;
import tripous.webdesk.WebFormProviderContext;
import tripous.webdesk.WebFormProviderPacket;
import tripous.webdesk.WebFormProviders;
import tripous.webdesk.WebFormSelectPacket;

import static org.junit.jupiter.api.Assertions.*;

/** Exercises local, remote and standalone provider paths using precompiled HTML. */
class WebFormProviderTest {
    private final JteViewToStringConverter renderer =
            new JteViewToStringConverter(TemplateEngine.createPrecompiled(ContentType.Html));

    //  ● Fixture
    /** Builds a request with an independent form and user. */
    private WebFormProviderContext context(String name) {
        var form = new WebFormDef().setViewName("partials/webForm");
        form.setName(name);
        return new WebFormProviderContext(form, renderer, new UserContext(AppUser.builder().userName("Test").build()));
    }

    /** Renders directly without a view or local module. */
    @WebFormProviderAttribute("ProviderDashboard")
    private static class Dashboard extends WebFormProvider {
        /** Returns the current request's user name. */
        @Override
        protected String getHtml(WebFormProviderContext context) {
            return context.userContext().currentUser().userName();
        }
    }

    /** Supplies extra template data for a standalone select view. */
    private static class SelectViewProvider extends StandardWebFormProvider {
        /** Passes a named parameter through the renderer alongside the form. */
        @Override
        protected String getHtml(WebFormProviderContext context) {
            return context.viewToStringConverter().viewToString(context.form().viewName(),
                    context.form(), Map.of("SelectView", "Αθήνα <b>&"));
        }
    }

    //  ● Rendering
    /** Uses a case-insensitive custom registration to validate and render a form without a template. */
    @Test
    void registersCustomProvider() {
        var context = context("providerDASHBOARD");
        var form = context.form().setCustom(true).setViewName(null);
        assertThrows(IllegalStateException.class, form::checkDescriptor);
        WebFormProviders.register(new Dashboard());
        form.checkDescriptor();
        assertThrows(IllegalStateException.class, () -> WebFormProviders.register(new WebFormProvider() {
            /** Tries to register the same form using different case. */
            @Override
            protected String getName() {
                return "providerdashboard";
            }
            /** Must never replace the first provider. */
            @Override
            protected String getHtml(WebFormProviderContext request) {
                return "Duplicate";
            }
        }));
        var packet = WebFormProviders.execute(context);
        assertTrue(packet.isCustom());
        assertEquals("Test", packet.html());
        assertEquals("", packet.module());
        assertTrue(packet.selectList().isEmpty());
    }
    /** Concurrent requests to a shared provider keep their own user and packet. */
    @Test
    void isolatesUsers() throws Exception {
        var request = context("SharedDashboard");
        WebFormProviders.register(new Dashboard() {
            /** Registers a different form from the annotated base class. */
            @Override
            protected String getName() {
                return "SharedDashboard";
            }
        });
        try (var pool = Executors.newFixedThreadPool(4)) {
            List<Future<WebFormProviderPacket>> results = IntStream.range(0, 20).mapToObj(index ->
                    pool.submit(() -> {
                        var user = AppUser.builder().userName("User" + index).build();
                        return WebFormProviders.execute(new WebFormProviderContext(request.form(), renderer,
                                new UserContext(user)));
                    })).toList();
            for (int i = 0; i < results.size(); i++) {
                var packet = results.get(i).get();
                assertEquals("User" + i, packet.html());
                assertTrue(packet.cssFiles().isEmpty());
                packet.cssFiles().add("local.css");
            }
        }
    }
    /** Rejects unnamed providers and missing requests. */
    @Test
    void rejectsInvalidArguments() {
        assertThrows(IllegalArgumentException.class, () -> WebFormProviders.register(new StandardWebFormProvider()));
        assertThrows(NullPointerException.class, () -> WebFormProviders.register(null));
        assertThrows(NullPointerException.class, () -> WebFormProviders.execute(null));
        assertThrows(NullPointerException.class, () -> new StandardWebFormProvider().execute(null));
    }
    /** A directly executed provider can pass request data without changing the registered fallback. */
    @Test
    void rendersStandaloneView() {
        var context = context("Sales");
        var packet = new SelectViewProvider().execute(context);
        assertEquals("<section>Sales <strong>Αθήνα &lt;b&gt;&amp;</strong></section>", packet.html().strip());
        assertEquals("<section>Sales <strong>Default</strong></section>", WebFormProviders.execute(context).html().strip());
    }
    /** Remote hosts append selects after rendering without affecting later requests. */
    @Test
    void acceptsRemoteSelects() {
        var context = context("RemoteStock");
        context.form().cssFiles().add("stock.css");
        context.form().javaScriptFiles().addAll(List.of("a.js", "b.js"));
        var result = WebFormProviders.execute(context);
        assertTrue(result.selectList().isEmpty());
        result.selectList().add(new WebFormSelectPacket().setName("Remote"));
        result.cssFiles().clear();
        result.javaScriptFiles().clear();
        var copy = Json.deserialize(Json.serialize(result), WebFormProviderPacket.class);
        assertEquals("Remote", copy.selectList().getFirst().name());
        var next = WebFormProviders.execute(context);
        assertTrue(next.selectList().isEmpty());
        assertEquals(List.of("stock.css"), next.cssFiles());
        assertEquals(List.of("a.js", "b.js"), next.javaScriptFiles());
    }

    //  ● Browser contract
    /** Checks the full set of browser properties and excludes SQL, filter values and server state. */
    @Test
    void serializesLocalModule() {
        var module = DataRegistry.addModule("ProviderInventory");
        try {
            var select = module.selectList().add("Stock", "select private_column from stock", "Stock").setUseFilters(true);
            select.addFilter("Price", "UnitPrice", DataFieldType.Decimal, BoolOp.And, ConditionOp.Greater, "Price")
                    .setValue(123);
            var context = context("Product");
            context.form().setModule("providerinventory").setReadOnly(true).setGroup("Inventory")
                    .setJsFormClassType("App.Product").setJsDataModuleClassType("App.Inventory");
            var packet = WebFormProviders.execute(context);
            assertEquals(2, packet.selectList().size());
            assertEquals("DEFAULT", packet.selectList().getFirst().name());
            var response = new RemoteResponse();
            response.setResult("Form", packet);
            var form = (Map<?, ?>) response.toJsonObject().get("Form");
            assertEquals(Set.of("Name", "TitleKey", "Title", "Module", "ViewName", "ItemViewName", "Group",
                    "IsReadOnly", "IsCustom", "JsFormClassType", "JsDataModuleClassType", "Html",
                    "SelectList", "CssFiles", "JavaScriptFiles"), form.keySet());
            assertEquals(true, form.get("IsReadOnly"));
            assertEquals(false, form.get("IsCustom"));
            assertEquals("App.Product", form.get("JsFormClassType"));
            assertEquals("App.Inventory", form.get("JsDataModuleClassType"));
            assertEquals("Products", form.get("TitleKey"));
            var query = (Map<?, ?>) ((List<?>) form.get("SelectList")).get(1);
            assertEquals(Set.of("Name", "TitleKey", "Title", "UseFilters", "Filters"), query.keySet());
            assertEquals(true, query.get("UseFilters"));
            assertEquals("Stock", query.get("Name"));
            assertEquals(List.of(Map.of("Name", "Price", "TitleKey", "Price", "Title", "Price",
                    "FieldName", "UnitPrice", "FilterDataType", "Decimal", "BoolOp", "And",
                    "ConditionOp", "Greater")), query.get("Filters"));
        } finally {
            DataRegistry.modules().remove(module);
        }
    }
}
