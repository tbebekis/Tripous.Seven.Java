/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous;

import tripous.internal.json.JsonDefaultText;

import java.util.EnumSet;
import java.util.Objects;
import java.util.StringJoiner;
import java.util.function.IntFunction;

/** Describes a command or group independently of the host's execution handlers. */
public class CommandDef extends BaseDef {
    private String imageFileName;
    private String form;
    private String page;
    private String group;
    private CommandDisplayMode displayMode = CommandDisplayMode.TabPage;
    private boolean isSync;
    private boolean isAsync;
    private boolean isToggle;
    private EnumSet<UserLevel> securityLevel = EnumSet.noneOf(UserLevel.class);
    private EnumSet<CommandPlace> placeIn = EnumSet.noneOf(CommandPlace.class);
    private DefList<CommandDef> children = new DefList<>(CommandDef.class);

    //  ● Flag conversion
    /** Writes C# flag names in ascending bit order. */
    private static String flagNames(EnumSet<?> flags) {
        var names = new StringJoiner(", ").setEmptyValue("None");
        flags.forEach(flag -> names.add(flag.name()));
        return names.toString();
    }
    /** Resolves named flags or a complete checked integer mask before replacing a flag set. */
    private static <T extends Enum<T>> EnumSet<T> parseFlags(Class<T> type, String value,
                                                               IntFunction<EnumSet<T>> fromMask) {
        if (value == null) {
            throw new IllegalArgumentException(type.getSimpleName() + " flags cannot be null.");
        }
        String text = value.strip();
        if (text.matches("[+-]?[0-9]+")) {
            return fromMask.apply(Integer.parseInt(text));
        }
        var flags = EnumSet.noneOf(type);
        var known = EnumSet.allOf(type);
        for (String part : value.split(",", -1)) {
            String name = part.strip();
            flags.add(known.stream().filter(flag -> flag.name().equalsIgnoreCase(name))
                    .findFirst().orElseThrow(() -> new IllegalArgumentException("Unknown " + type.getSimpleName() + ": " + name)));
        }
        return flags;
    }

    //  ● Construction
    /** Creates an unrestricted definition with no execution mode or predefined placement. */
    public CommandDef() {
    }

    //  ● Operations
    /** Checks the name and recursively validates all child definitions. */
    @Override
    public void checkDescriptor() {
        super.checkDescriptor();
        children.checkDescriptors();
    }
    /** Returns whether the definition declares at least one execution mode. */
    public boolean canExecute() {
        return isSync || isAsync;
    }
    /** Copies the definition and its complete child tree. */
    @Override
    public CommandDef clone() {
        return (CommandDef) super.clone();
    }

    //  ● Presentation
    /** Returns the image file name. */
    public String imageFileName() {
        return imageFileName;
    }
    /** Sets the image file name. */
    public CommandDef setImageFileName(String value) {
        if (!Objects.equals(imageFileName, value)) {
            imageFileName = value;
            notifyPropertyChanged("imageFileName");
        }
        return this;
    }
    /** Returns the target form name. */
    public String form() {
        return form;
    }
    /** Sets the target form name. */
    public CommandDef setForm(String value) {
        if (!Objects.equals(form, value)) {
            form = value;
            notifyPropertyChanged("form");
        }
        return this;
    }
    /** Returns the target page name. */
    public String page() {
        return page;
    }
    /** Sets the target page name. */
    public CommandDef setPage(String value) {
        if (!Objects.equals(page, value)) {
            page = value;
            notifyPropertyChanged("page");
        }
        return this;
    }
    /** Returns the presentation group. */
    public String group() {
        return group;
    }
    /** Sets the presentation group. */
    public CommandDef setGroup(String value) {
        if (!Objects.equals(group, value)) {
            group = value;
            notifyPropertyChanged("group");
        }
        return this;
    }
    /** Returns how the target form opens. */
    public CommandDisplayMode displayMode() {
        return displayMode;
    }
    /** Sets how the target form opens. */
    @JsonDefaultText("TabPage")
    public CommandDef setDisplayMode(CommandDisplayMode value) {
        Objects.requireNonNull(value, "displayMode");
        if (displayMode != value) {
            displayMode = value;
            notifyPropertyChanged("displayMode");
        }
        return this;
    }

    //  ● Execution and toggle settings
    /** Returns whether synchronous execution is supported. */
    @JsonProperty("IsSync")
    public boolean isSync() {
        return isSync;
    }
    /** Sets whether synchronous execution is supported. */
    @JsonProperty("IsSync")
    public CommandDef setSync(boolean value) {
        if (isSync != value) {
            isSync = value;
            notifyPropertyChanged("isSync");
        }
        return this;
    }
    /** Returns whether asynchronous execution is supported. */
    @JsonProperty("IsAsync")
    public boolean isAsync() {
        return isAsync;
    }
    /** Sets whether asynchronous execution is supported. */
    @JsonProperty("IsAsync")
    public CommandDef setAsync(boolean value) {
        if (isAsync != value) {
            isAsync = value;
            notifyPropertyChanged("isAsync");
        }
        return this;
    }
    /** Returns whether the command appears as a toggle. */
    @JsonProperty("IsToggle")
    public boolean isToggle() {
        return isToggle;
    }
    /** Sets whether the command appears as a toggle. */
    @JsonProperty("IsToggle")
    public CommandDef setToggle(boolean value) {
        if (isToggle != value) {
            isToggle = value;
            notifyPropertyChanged("isToggle");
        }
        return this;
    }

    //  ● Required levels
    /** Returns a copy of the required levels. */
    @JsonIgnore
    public EnumSet<UserLevel> securityLevel() {
        return securityLevel.clone();
    }
    /** Sets the required levels to a single flag or None. */
    public CommandDef setSecurityLevel(UserLevel value) {
        return setSecurityLevel(EnumSet.of(value));
    }
    /** Copies the required levels, removing the zero flag. */
    public CommandDef setSecurityLevel(EnumSet<UserLevel> value) {
        var next = value.clone();
        next.remove(UserLevel.None);
        if (!securityLevel.equals(next)) {
            securityLevel = next;
            notifyPropertyChanged("securityLevel");
        }
        return this;
    }
    /** Writes the required levels as C# flag names. */
    @JsonProperty("SecurityLevel")
    public String jsonSecurityLevel() {
        return flagNames(securityLevel);
    }
    /** Reads the required levels from C# names or a mask. */
    @JsonDefaultText("None")
    public void setJsonSecurityLevel(String value) {
        setSecurityLevel(parseFlags(UserLevel.class, value, UserLevel::fromMask));
    }

    //  ● Placements
    /** Returns a copy of the placements. */
    @JsonIgnore
    public EnumSet<CommandPlace> placeIn() {
        return placeIn.clone();
    }
    /** Sets the placements to a single flag or None. */
    public CommandDef setPlaceIn(CommandPlace value) {
        return setPlaceIn(EnumSet.of(value));
    }
    /** Copies the placements, removing the zero flag. */
    public CommandDef setPlaceIn(EnumSet<CommandPlace> value) {
        var next = value.clone();
        next.remove(CommandPlace.None);
        if (!placeIn.equals(next)) {
            placeIn = next;
            notifyPropertyChanged("placeIn");
        }
        return this;
    }
    /** Writes the placements as C# flag names. */
    @JsonProperty("PlaceIn")
    public String jsonPlaceIn() {
        return flagNames(placeIn);
    }
    /** Reads the placements from C# names or a mask. */
    @JsonDefaultText("None")
    public void setJsonPlaceIn(String value) {
        setPlaceIn(parseFlags(CommandPlace.class, value, CommandPlace::fromMask));
    }

    //  ● Children
    /** Returns the live, ordered child definitions. */
    public DefList<CommandDef> children() {
        return children;
    }
    /** Replaces the child list, treating null as an empty group. */
    public CommandDef setChildren(DefList<CommandDef> value) {
        if (children != value) {
            children = value == null ? new DefList<>(CommandDef.class) : value;
            notifyPropertyChanged("children");
        }
        return this;
    }
}
