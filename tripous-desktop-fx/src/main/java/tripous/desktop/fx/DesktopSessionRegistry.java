/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.desktop.fx;

import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import tripous.IDef;
import tripous.Json;
import tripous.Strings;
import tripous.data.LocatorDef;
import tripous.data.LookupDef;
import tripous.data.ModuleDef;

/** Resolves independently loaded desktop definitions for a local or remote session. */
public final class DesktopSessionRegistry implements IRegistryItemFinder {
    private final Map<String, FormDef> forms;
    private final Map<String, ModuleDef> modules;
    private final Map<String, LookupDef> lookups;
    private final Map<String, LocatorDef> locators;
    private final List<FormDef> orderedForms;

    //  ● Indexing
    /** Rejects ambiguous names within each collection before publishing the session. */
    private static <T extends IDef> Map<String, T> index(String collection, T[] definitions) {
        if (definitions == null) {
            throw new IllegalStateException("Missing desktop registry collection: " + collection);
        }
        var result = new TreeMap<String, T>(String.CASE_INSENSITIVE_ORDER);
        for (var item : definitions) {
            if (item == null || Strings.trim(item.name()).isEmpty()) {
                throw new IllegalStateException("Invalid definition in " + collection + ".");
            }
            if (result.putIfAbsent(item.name(), item) != null) {
                throw new IllegalStateException("Duplicate name in " + collection + ": " + item.name());
            }
        }
        return result;
    }
    /** Finds the original name without changing its spelling or trimming nonblank keys. */
    private static <T> T find(Map<String, T> items, String name) {
        return Strings.trim(name).isEmpty() ? null : items.get(name);
    }

    //  ● Construction
    /** Restores runtime links and resolves module references only within this packet. */
    private DesktopSessionRegistry(DesktopRegistryPacket packet) {
        forms = index("Forms", packet.forms());
        modules = index("Modules", packet.modules());
        lookups = index("Lookups", packet.lookups());
        locators = index("Locators", packet.locators());
        orderedForms = List.of(packet.forms());
        for (var module : packet.modules()) {
            module.updateReferences();
        }
        for (var locator : packet.locators()) {
            locator.updateReferences();
        }
        for (var form : orderedForms) {
            form.updateReferences();
            if (!Strings.trim(form.module()).isEmpty() && findModule(form.module()) == null) {
                throw new IllegalStateException("Module '" + form.module() + "' was not found for form '"
                        + form.name() + "'.");
            }
        }
    }

    //  ● Loading
    /** Loads a new session without changing the local form or data registries. */
    public static DesktopSessionRegistry loadJson(String text) {
        var packet = Strings.trim(text).isEmpty() ? null : Json.deserialize(text, DesktopRegistryPacket.class);
        if (packet == null) {
            throw new IllegalStateException("The desktop registry packet is empty.");
        }
        return new DesktopSessionRegistry(packet);
    }

    //  ● Definitions
    /** Returns the named form or null if absent. */
    @Override
    public FormDef findForm(String name) {
        return find(forms, name);
    }
    /** Returns the named module or null if absent. */
    @Override
    public ModuleDef findModule(String name) {
        return find(modules, name);
    }
    /** Returns the named lookup or null if absent. */
    @Override
    public LookupDef findLookup(String name) {
        return find(lookups, name);
    }
    /** Returns the named locator or null if absent. */
    @Override
    public LocatorDef findLocator(String name) {
        return find(locators, name);
    }

    //  ● Properties
    /** Returns the session forms in their original registration order. */
    public List<FormDef> forms() {
        return orderedForms;
    }
}
