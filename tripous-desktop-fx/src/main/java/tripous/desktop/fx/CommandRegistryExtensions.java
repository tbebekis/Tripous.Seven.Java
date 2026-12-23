/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.desktop.fx;

import java.util.EnumSet;
import java.util.function.BiFunction;

import tripous.Command;
import tripous.CommandDef;
import tripous.CommandPlace;
import tripous.CommandRegistry;
import tripous.UserContext;

/** Registers desktop form commands without introducing desktop types into the core registry. */
public final class CommandRegistryExtensions {
    //  ● Construction
    /** Prevents construction of this utility class. */
    private CommandRegistryExtensions() {
    }

    //  ● Registration
    /** Registers a synchronous form command for one UI surface. */
    public static CommandDef registerDataFormCommand(CommandRegistry registry, FormDef form, String title,
                                                     String imageFileName, CommandPlace placeIn,
                                                     BiFunction<Command, UserContext, Object> executeFunc) {
        return registerDataFormCommand(registry, form, title, imageFileName, EnumSet.of(placeIn), executeFunc);
    }
    /** Registers the form's show command and returns the same definition for use in the UI. */
    public static CommandDef registerDataFormCommand(CommandRegistry registry, FormDef form, String title,
                                                     String imageFileName, EnumSet<CommandPlace> placeIn,
                                                     BiFunction<Command, UserContext, Object> executeFunc) {
        var definition = form.createShowCommand(imageFileName);
        definition.setTitleKey(title);
        definition.setPlaceIn(placeIn);
        registry.register(Command.builder(definition).executeFunc(executeFunc).build());
        return definition;
    }
}
