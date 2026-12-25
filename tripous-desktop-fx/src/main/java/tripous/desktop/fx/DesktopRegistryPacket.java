/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.desktop.fx;

import tripous.Json;
import tripous.data.DataRegistry;
import tripous.data.LocatorDef;
import tripous.data.LookupDef;
import tripous.data.ModuleDef;

/** Carries the four definition collections used by a desktop session. */
public final class DesktopRegistryPacket {
    private FormDef[] forms = new FormDef[0];
    private ModuleDef[] modules = new ModuleDef[0];
    private LookupDef[] lookups = new LookupDef[0];
    private LocatorDef[] locators = new LocatorDef[0];

    //  ● Construction
    /** Creates an empty packet, including defaults for absent JSON properties. */
    public DesktopRegistryPacket() {
    }

    //  ● Export
    /** Serializes the current local definitions in registration order. */
    public static String exportLocalJson() {
        var packet = new DesktopRegistryPacket();
        packet.forms = DesktopRegistry.forms().toArray(FormDef[]::new);
        packet.modules = DataRegistry.modules().toArray(ModuleDef[]::new);
        packet.lookups = DataRegistry.lookups().toArray(LookupDef[]::new);
        packet.locators = DataRegistry.locators().toArray(LocatorDef[]::new);
        return Json.serialize(packet);
    }

    //  ● Properties
    /** Returns the forms in packet order. */
    public FormDef[] forms() {
        return forms;
    }
    /** Sets the forms supplied by the packet. */
    public void setForms(FormDef[] value) {
        forms = value;
    }
    /** Returns the modules in packet order. */
    public ModuleDef[] modules() {
        return modules;
    }
    /** Sets the modules supplied by the packet. */
    public void setModules(ModuleDef[] value) {
        modules = value;
    }
    /** Returns the lookups in packet order. */
    public LookupDef[] lookups() {
        return lookups;
    }
    /** Sets the lookups supplied by the packet. */
    public void setLookups(LookupDef[] value) {
        lookups = value;
    }
    /** Returns the locators in packet order. */
    public LocatorDef[] locators() {
        return locators;
    }
    /** Sets the locators supplied by the packet. */
    public void setLocators(LocatorDef[] value) {
        locators = value;
    }
}
