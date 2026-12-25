/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.tests.fx;

import java.util.Locale;
import java.util.NoSuchElementException;
import java.util.UUID;
import java.util.concurrent.CompletionStage;

import javafx.scene.control.ComboBox;
import org.junit.jupiter.api.Test;
import tripous.TypeStore;
import tripous.data.DataColumn;
import tripous.data.DataRegistry;
import tripous.data.FieldDef;
import tripous.data.LocatorDef;
import tripous.data.LocatorRequest;
import tripous.data.LocatorResult;
import tripous.data.LookupDef;
import tripous.data.LookupItem;
import tripous.data.LookupSource;
import tripous.data.ModuleDef;
import tripous.desktop.fx.DesktopRegistry;
import tripous.desktop.fx.FormDef;
import tripous.desktop.fx.IDetailReferenceSource;
import tripous.desktop.fx.IRegistryItemFinder;
import tripous.desktop.fx.LocatorBox;
import tripous.desktop.fx.TripousDesktopException;
import tripous.desktop.fx.UiItemContext;

import static org.junit.jupiter.api.Assertions.*;

/** Exercises per-opening definitions independently from the reference data provider. */
class RegistryItemFinderTest extends FxTest {
    private enum PriorityChoice {
        Normal, Urgent
    }

    /** Resolves private definitions without registering them globally. */
    private record Finder(LookupDef lookup, LocatorDef locator) implements IRegistryItemFinder {
        /** This fixture supplies no forms. */
        @Override
        public FormDef findForm(String name) {
            return null;
        }
        /** This fixture supplies no modules. */
        @Override
        public ModuleDef findModule(String name) {
            return null;
        }
        /** Resolves the private lookup. */
        @Override
        public LookupDef findLookup(String name) {
            return lookup.name().equalsIgnoreCase(name) ? lookup : null;
        }
        /** Resolves the private locator. */
        @Override
        public LocatorDef findLocator(String name) {
            return locator.name().equalsIgnoreCase(name) ? locator : null;
        }
    }

    /** Exposes reference services that must remain idle while connecting a context. */
    private static final class References extends UiItemDetailsTest.Source implements IDetailReferenceSource {
        //  ● Construction
        /** Creates the work tables without loading choices. */
        References(ModuleDef def) {
            super(def);
        }

        //  ● References
        /** Rejects an unexpected lookup read during binding. */
        @Override
        public LookupSource getLookup(FieldDef field) {
            throw new AssertionError("Unexpected lookup read");
        }
        /** Rejects an unexpected reload during binding. */
        @Override
        public CompletionStage<LookupSource> reloadLookupAsync(FieldDef field) {
            throw new AssertionError("Unexpected lookup reload");
        }
        /** Rejects an unexpected search during binding. */
        @Override
        public CompletionStage<LocatorResult> searchLocatorAsync(FieldDef field, LocatorRequest request) {
            throw new AssertionError("Unexpected locator search");
        }
    }

    //  ● Registry resolution
    /** The default finder sees late registration and removal through all four live lists. */
    @Test
    void usesLiveRegistries() {
        try (var context = new UiItemContext()) {
            var finder = context.registryFinder();
            String name = "Finder" + UUID.randomUUID();
            String key = name.toLowerCase(Locale.ROOT);
            var form = DesktopRegistry.addForm(name);
            var module = DataRegistry.addModule(name);
            var lookup = DataRegistry.addLookup(name);
            var locator = DataRegistry.addLocator(name);
            try {
                assertSame(form, finder.findForm(key));
                assertSame(module, finder.findModule(key));
                assertSame(lookup, finder.findLookup(key));
                assertSame(locator, finder.findLocator(key));
            } finally {
                DesktopRegistry.forms().remove(form);
                DataRegistry.modules().remove(module);
                DataRegistry.lookups().remove(lookup);
                DataRegistry.locators().remove(locator);
            }
            assertNull(finder.findForm(key));
            assertNull(finder.findModule(key));
            assertNull(finder.findLookup(key));
            assertNull(finder.findLocator(key));
        }
    }
    /** The primary and one-to-one binders use the same private definitions. */
    @Test
    void sharesFinderWithinOpening() throws Exception {
        onFx(() -> {
            TypeStore.register(PriorityChoice.class);
            var lookup = new LookupDef().setEnumTypeName(PriorityChoice.class.getName());
            lookup.setName("PrivatePriority");
            var locator = new LocatorDef();
            locator.setName("PrivateCustomer");
            locator.addFields("Name");
            locator.addSearchFields("Name");
            locator.addResultFields("Name");
            var finder = new Finder(lookup, locator);
            var def = new ModuleDef();
            def.table().setName("Orders");
            var priority = def.table().addInteger("Priority").setLookupSource("privatepriority");
            var profile = def.table().addDetail("Profile", "Id", "OrderId");
            profile.setOneToOne(true);
            var customer = profile.addInteger("CustomerId").setLocator("privatecustomer");
            try (var source = new UiItemDetailsTest.Source(def); var box = new LocatorBox();
                 var context = new UiItemContext(); var local = new UiItemContext()) {
                var colPriority = new DataColumn<>("Priority", Integer.class);
                source.getTable("Orders").addColumn(colPriority);
                source.getTable("Orders").loadRow(1);
                source.getTable("Profile").addColumn(new DataColumn<>("CustomerId", Integer.class));
                source.getTable("Profile").loadRow(10);
                context.bindDataSource(def, source, finder);
                assertSame(finder, context.registryFinder());
                assertNull(context.detailReferences());
                var cbo = new ComboBox<LookupItem>();
                context.itemBinder().bindLookup(cbo, colPriority, priority);
                assertEquals("Urgent", cbo.getValue().toString());
                context.createOneToOneBinder(profile).bind(box, customer);
                assertSame(locator, box.locatorDef());
                assertEquals(10, box.keyValue());
                assertNull(local.registryFinder().findLookup(lookup.name()));
                assertNull(local.registryFinder().findLocator(locator.name()));
            }
            return null;
        });
    }
    /** A missing private definition cannot accidentally resolve to a local registry entry. */
    @Test
    void rejectsMissingPrivateDefinitions() throws Exception {
        onFx(() -> {
            String name = "Local" + UUID.randomUUID();
            var lookup = DataRegistry.addLookup(name);
            var locator = DataRegistry.addLocator(name);
            var def = new ModuleDef();
            def.table().setName("Orders");
            var field = def.table().addInteger("IdRef").setLocator(name);
            try (var source = new UiItemDetailsTest.Source(def); var context = new UiItemContext();
                 var box = new LocatorBox()) {
                var colId = new DataColumn<>("IdRef", Integer.class);
                source.getTable("Orders").addColumn(colId);
                context.bindDataSource(def, source, new Finder(new LookupDef(), new LocatorDef()));
                var binder = context.itemBinder();
                assertThrows(NoSuchElementException.class, () -> binder.bind(box, field));
                assertThrows(NoSuchElementException.class, () -> binder.bindLookup(new ComboBox<>(), colId, name));
                assertTrue(binder.bindings().isEmpty());
            } finally {
                DataRegistry.lookups().remove(lookup);
                DataRegistry.locators().remove(locator);
            }
            return null;
        });
    }

    //  ● Reference capability
    /** Discovery borrows the provider only for the lifetime of a successfully bound context. */
    @Test
    void discoversReferenceSource() {
        var def = new ModuleDef();
        def.table().setName("Orders");
        var finder = new Finder(new LookupDef(), new LocatorDef());
        try (var source = new References(def); var context = new UiItemContext()) {
            var original = context.registryFinder();
            assertNull(context.detailReferences());
            assertThrows(NullPointerException.class, () -> context.bindDataSource(def, source, null));
            assertNull(context.detailReferences());
            assertSame(original, context.registryFinder());
            context.bindDataSource(def, source, finder);
            assertSame(source, context.detailReferences());
            assertThrows(TripousDesktopException.class, () -> context.bindDataSource(def, source));
            assertSame(finder, context.registryFinder());
            context.close();
            assertNull(context.detailReferences());
            assertSame(original, context.registryFinder());
            assertNotNull(source.getTable("Orders").dataView());
        }
    }
}
