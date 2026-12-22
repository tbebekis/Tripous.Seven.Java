/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.tests;

import org.junit.jupiter.api.Test;
import tripous.BaseDef;
import tripous.IDef;
import tripous.Json;
import tripous.JsonProperty;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/** Exercises descriptor state, notifications and loading through the public API. */
class BaseDefTest {
    /** Records the state visible to a derived descriptor after loading. */
    public static class SampleDef extends BaseDef {
        private String value = "initial";
        private final List<BaseDef> children = new ArrayList<>();
        private int updates;
        private boolean keyWasEmpty;

        //  ● Properties
        /** Returns the sample value. */
        public String value() {
            return value;
        }
        /** Assigns the sample value. */
        public SampleDef setValue(String value) {
            this.value = value;
            return this;
        }
        /** Returns the owned descriptors. */
        @JsonProperty
        public List<BaseDef> children() {
            return children;
        }

        //  ● Loading
        /** Records each reference update and the state of the explicit title key. */
        @Override
        public void updateReferences() {
            updates++;
            keyWasEmpty = isTitleKeyEmpty();
        }
    }

    //  ● Properties
    /** The fallback name is available for display but cannot satisfy validation. */
    @Test
    void requiresExplicitName() {
        IDef descriptor = new BaseDef();
        assertEquals(BaseDef.class.getName(), descriptor.name());
        assertThrows(IllegalStateException.class, descriptor::checkDescriptor);
        descriptor.setName("  ");
        assertThrows(IllegalStateException.class, descriptor::checkDescriptor);
        descriptor.setName("Customer");
        descriptor.checkDescriptor();
        assertEquals("Customer", descriptor.toString());
        assertEquals("Customer", descriptor.titleKey());
        assertEquals("Customer", descriptor.title());
    }
    /** Only actual changes notify listeners, in dependency order. */
    @Test
    void notifiesDependentProperties() {
        var descriptor = new BaseDef();
        var changes = new ArrayList<String>();
        descriptor.addPropertyChangedListener(args -> changes.add(args.propertyName()));
        descriptor.setName("Customer");
        descriptor.setName("Customer");
        assertEquals(List.of("name", "titleKey", "title"), changes);
        changes.clear();
        descriptor.setTitleKey("CustomerTitle");
        descriptor.setTitleKey("CustomerTitle");
        assertEquals(List.of("titleKey", "title"), changes);
        assertEquals("CustomerTitle", descriptor.titleKey());
        assertEquals("Customer Title", descriptor.title());
    }

    //  ● Copying
    /** Assignment restores implicit keys before notification and keeps local runtime state. */
    @Test
    void assignsOnceAndRetainsListenersAndTag() {
        var source = new SampleDef();
        source.setName("Customer");
        var target = new SampleDef();
        var tag = new Object();
        target.setTag(tag);
        var changes = new ArrayList<String>();
        target.addPropertyChangedListener(args -> changes.add(args.propertyName()));
        target.assign(source);
        assertEquals(1, target.updates);
        assertTrue(target.keyWasEmpty);
        assertEquals("Customer", target.name());
        assertSame(tag, target.tag());
        assertTrue(changes.contains("name"));
        target.assign(target);
        assertThrows(NullPointerException.class, () -> target.assign(null));
        assertEquals(1, target.updates);
        target.setName("Contact");
        assertEquals("Contact", target.titleKey());
        source.setTitleKey("Customer");
        target.assign(source);
        target.setName("Contact");
        assertEquals("Customer", target.titleKey());
    }
    /** Cloning copies children independently and clearing restores constructor defaults. */
    @Test
    void clonesAndClearsConcreteDescriptor() {
        var source = new SampleDef().setValue("changed");
        source.setTag("local");
        var child = new BaseDef();
        child.setName("Child");
        source.children().add(child);
        var copy = (SampleDef) source.clone();
        assertNotSame(source, copy);
        assertNull(copy.tag());
        assertEquals(1, copy.updates);
        assertTrue(copy.keyWasEmpty);
        assertThrows(IllegalStateException.class, copy::checkDescriptor);
        assertEquals("changed", copy.value());
        var children = copy.children();
        assertNotSame(child, children.getFirst());
        assertEquals("Child", children.getFirst().name());
        copy.setName("Customer");
        copy.setTitleKey("Title");
        copy.setTag("keep");
        copy.clear();
        assertSame(children, copy.children());
        assertTrue(children.isEmpty());
        assertEquals(1, source.children().size());
        assertEquals("initial", copy.value());
        assertEquals("keep", copy.tag());
        assertEquals(2, copy.updates);
        assertTrue(copy.keyWasEmpty);
        assertThrows(IllegalStateException.class, copy::checkDescriptor);
    }

    //  ● JSON
    /** JSON contains effective keys and excludes runtime data and computed properties. */
    @Test
    void serializesOnlyDescriptorData() {
        var descriptor = new BaseDef();
        descriptor.setName("Customer");
        descriptor.setTag("private");
        var data = Json.deserialize(Json.serialize(descriptor), Map.class);
        assertEquals(Map.of("Name", "Customer", "TitleKey", "Customer"), data);
    }
    /** Both public JSON paths update references exactly once per load. */
    @Test
    void updatesReferencesAfterLoading() {
        var descriptor = Json.deserialize("{\"Name\":\"Customer\"}", SampleDef.class);
        assertEquals(1, descriptor.updates);
        assertTrue(descriptor.keyWasEmpty);
        Json.populateObject(descriptor, "{\"Name\":\"Contact\",\"TitleKey\":\"Caption\",\"Tag\":42}");
        assertEquals(2, descriptor.updates);
        assertFalse(descriptor.keyWasEmpty);
        assertEquals("Caption", descriptor.titleKey());
        assertNull(descriptor.tag());
    }
}
