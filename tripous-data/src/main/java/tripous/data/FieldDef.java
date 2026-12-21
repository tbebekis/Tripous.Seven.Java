/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.data;

import tripous.BaseDef;
import tripous.IDef;
import tripous.JsonIgnore;
import tripous.JsonProperty;

import java.math.BigDecimal;
import java.time.DateTimeException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Collections;
import java.util.EnumSet;
import java.util.Objects;
import java.util.StringJoiner;
import java.util.regex.Pattern;

/** Describes a field used by a data module, including its storage and presentation rules. */
public class FieldDef extends BaseDef {
    public static final String defaultGroup = "General";
    private static final Pattern integerText = Pattern.compile("[+-]?[0-9]+");
    private static final Pattern numberText = Pattern.compile("[+-]?(?:[0-9]+(?:[.][0-9]*)?|[.][0-9]+)");
    private static final Pattern dateText = Pattern.compile("(?!0000)[0-9]{4}-[0-9]{2}-[0-9]{2}");
    private static final Pattern dateTimeText = Pattern.compile(dateText.pattern()
            + "T[0-9]{2}:[0-9]{2}:[0-9]{2}(?:[.][0-9]{1,7})?");
    private EnumSet<FieldFlags> flags = EnumSet.noneOf(FieldFlags.class);
    private TableDef tableDef;
    private String alias;
    private DataFieldType dataType = DataFieldType.String;
    private int maxLength = -1;
    private String defaultValue;
    private String expression;
    private String snapshotOf;
    private String group;
    private boolean isNullable = true;
    private DateTimeDisplayMode dateTimeDisplayMode = DateTimeDisplayMode.Default;
    private String displayFormat;
    private String editFormat;
    private int displayWidth;
    private String lookupSource;
    private String locator;
    private int decimals = -1;
    private String toolTip;
    // TODO: Add the TableDef owner and resolve implicit join titles as Alias__Name with TableDef.

    /** Identifies a projected column used to populate a stored snapshot. */
    record SnapshotSource(String alias, String column) {
    }

    //  ● Private methods
    /** Tests an optional descriptor string. */
    private static boolean blank(String text) {
        return text == null || text.isBlank();
    }
    /** Requires invariant syntax before using a Java conversion routine. */
    private static String checkedText(Pattern pattern, String text) {
        if (!pattern.matcher(text).matches()) {
            throw new IllegalArgumentException("Invalid default syntax.");
        }
        return text;
    }
    /** Converts Boolean literals to the integer representation used by Tripous. */
    private static int parseBoolean(String text) {
        if ("true".equalsIgnoreCase(text)) {
            return 1;
        }
        if ("false".equalsIgnoreCase(text)) {
            return 0;
        }
        throw new IllegalArgumentException("Expected true or false.");
    }
    /** Builds an independent set from fluent arguments, including an empty argument list. */
    private static EnumSet<FieldFlags> flagSet(FieldFlags... values) {
        var result = EnumSet.noneOf(FieldFlags.class);
        Collections.addAll(result, values);
        return result;
    }
    /** Notifies listeners of the changed declaration and both dependent SQL properties. */
    private void notifyStorageChange(String property) {
        notifyPropertyChanged(property);
        notifyPropertyChanged("isNativeField");
        notifyPropertyChanged("isNoInsertOrUpdate");
    }

    //  ● Construction
    /** Creates a nullable string field without a declared default. */
    public FieldDef() {
    }

    //  ● Ownership
    /** Returns the owning table, or null for a standalone field. */
    @JsonIgnore
    public TableDef tableDef() {
        return tableDef;
    }
    /** Restores the runtime link when a table is built or loaded. */
    void setTableDef(TableDef value) {
        tableDef = value;
    }
    /** Resolves implicit join titles independently of the projected column name. */
    @Override
    protected String getTitleKey() {
        return isTitleKeyEmpty() && tableDef != null && tableDef.isJoin()
                ? tableDef.alias() + "__" + name() : super.getTitleKey();
    }

    //  ● Descriptor operations
    /** Keeps unset presentation properties dynamic when copying or clearing a definition. */
    @Override
    public void assign(IDef source) {
        super.assign(source);
        if (source instanceof FieldDef other) {
            setGroup(other.group);
            setToolTip(other.toolTip);
        }
    }
    /** Validates the field and the definitions referenced by its lookup and locator names. */
    @Override
    public void checkDescriptor() {
        super.checkDescriptor();
        if (dataType == null || dataType == DataFieldType.None) {
            throw new IllegalStateException("Field '" + name() + "' requires a valid data type.");
        }
        if (dateTimeDisplayMode != DateTimeDisplayMode.Default && dataType != DataFieldType.DateTime
                && !(dateTimeDisplayMode == DateTimeDisplayMode.DateOnly && dataType == DataFieldType.Date)) {
            throw new IllegalStateException("Incompatible date-time display mode for field '" + name() + "'.");
        }
        if (isNativeField()) {
            DataTableDef.validateIdentifier(name());
            if (!name().codePoints().allMatch(ch -> ch == '_' || Character.isLetterOrDigit(ch))) {
                throw new IllegalStateException("Field '" + name() + "' cannot be used as a SQL parameter.");
            }
        }
        if (defaultValue != null) {
            if (!blank(expression)) {
                throw new IllegalStateException("Computed field '" + name() + "' cannot have a default value.");
            }
            parseDefaultValue();
        }
        if (isLookup()) {
            var definition = DataRegistry.lookups().find(lookupSource);
            if (definition == null) {
                throw new IllegalStateException("Field '" + name() + "' refers to unregistered lookup '" + lookupSource + "'.");
            }
            definition.checkDescriptor();
        }
        if (isLocator()) {
            var definition = DataRegistry.locators().find(locator);
            if (definition == null) {
                throw new IllegalStateException("Field '" + name() + "' refers to unregistered locator '" + locator + "'.");
            }
            definition.checkDescriptor();
        }
        if (!blank(snapshotOf)) {
            if (!isNativeField() || isNoInsertOrUpdate()) {
                throw new IllegalStateException("Snapshot field '" + name() + "' must be a writable database field.");
            }
            getSnapshotSource();
        }
    }

    //  ● Table construction
    /** Splits and validates the snapshot source before table mapping. */
    SnapshotSource getSnapshotSource() {
        var parts = Objects.toString(snapshotOf, "").split("\\.", -1);
        if (parts.length != 2 || parts[0].isBlank() || parts[1].isBlank()) {
            throw new IllegalStateException("Snapshot source for field '" + name() + "' must use Alias.Column.");
        }
        var result = new SnapshotSource(parts[0].strip(), parts[1].strip());
        DataTableDef.validateIdentifier(result.alias());
        DataTableDef.validateIdentifier(result.column());
        return result;
    }
    /** Converts a declared default to its in-memory column type independently of the locale. */
    Object parseDefaultValue() {
        if (defaultValue == null) {
            return null;
        }
        try {
            return switch (dataType) {
                case String, TextBlob -> defaultValue;
                case Integer -> Integer.valueOf(checkedText(integerText, defaultValue));
                case Int64 -> Long.valueOf(checkedText(integerText, defaultValue));
                case Double -> {
                    double number = Double.parseDouble(checkedText(numberText, defaultValue));
                    if (!Double.isFinite(number)) {
                        throw new IllegalArgumentException("Expected a finite number.");
                    }
                    yield number;
                }
                case Decimal, Decimal_ -> new BigDecimal(checkedText(numberText, defaultValue));
                case Boolean -> parseBoolean(defaultValue);
                case Date -> LocalDate.parse(checkedText(dateText, defaultValue));
                case DateTime -> LocalDateTime.parse(checkedText(dateTimeText, defaultValue));
                case Blob, None -> throw new IllegalArgumentException("Unsupported default type: " + dataType);
            };
        } catch (IllegalArgumentException | DateTimeException ex) {
            throw new IllegalStateException("Invalid default for field '" + name() + "'.", ex);
        }
    }

    //  ● Properties
    /** Returns the field alias. */
    public String alias() {
        return alias;
    }
    /** Sets the field alias. */
    public FieldDef setAlias(String value) {
        if (!Objects.equals(alias, value)) {
            alias = value;
            notifyPropertyChanged("alias");
        }
        return this;
    }
    /** Returns the logical field type. */
    public DataFieldType dataType() {
        return dataType;
    }
    /** Sets the logical field type. */
    public FieldDef setDataType(DataFieldType value) {
        if (dataType != value) {
            dataType = value;
            notifyPropertyChanged("dataType");
        }
        return this;
    }
    /** Returns the maximum string length. */
    public int maxLength() {
        return maxLength;
    }
    /** Sets the maximum string length. */
    public FieldDef setMaxLength(int value) {
        value = value > 0 ? value : -1;
        if (maxLength != value) {
            maxLength = value;
            notifyPropertyChanged("maxLength");
        }
        return this;
    }
    /** Returns the default as invariant text. */
    public String defaultValue() {
        return defaultValue;
    }
    /** Sets the default as invariant text. */
    public FieldDef setDefaultValue(String value) {
        if (!Objects.equals(defaultValue, value)) {
            defaultValue = value;
            notifyPropertyChanged("defaultValue");
        }
        return this;
    }
    /** Returns the in-memory calculation expression. */
    public String expression() {
        return expression;
    }
    /** Sets the in-memory calculation expression. */
    public FieldDef setExpression(String value) {
        if (!Objects.equals(expression, value)) {
            expression = value;
            notifyStorageChange("expression");
        }
        return this;
    }
    /** Returns the source of a stored snapshot. */
    public String snapshotOf() {
        return snapshotOf;
    }
    /** Sets the source of a stored snapshot. */
    public FieldDef setSnapshotOf(String value) {
        if (!Objects.equals(snapshotOf, value)) {
            snapshotOf = value;
            notifyPropertyChanged("snapshotOf");
        }
        return this;
    }
    /** Returns the presentation group. */
    public String group() {
        return blank(group) ? defaultGroup : group;
    }
    /** Sets the presentation group. */
    public FieldDef setGroup(String value) {
        if (!Objects.equals(group, value)) {
            group = value;
            notifyPropertyChanged("group");
        }
        return this;
    }
    /** Returns whether the field accepts null. */
    @JsonProperty("IsNullable")
    public boolean isNullable() {
        return isNullable;
    }
    /** Sets whether the field accepts null. */
    @JsonProperty("IsNullable")
    public FieldDef setNullable(boolean value) {
        if (isNullable != value) {
            isNullable = value;
            notifyPropertyChanged("isNullable");
        }
        return this;
    }
    /** Returns the date and time presentation mode. */
    @JsonIgnore
    public DateTimeDisplayMode dateTimeDisplayMode() {
        return dateTimeDisplayMode;
    }
    /** Sets the date and time presentation mode. */
    public FieldDef setDateTimeDisplayMode(DateTimeDisplayMode value) {
        value = Objects.requireNonNullElse(value, DateTimeDisplayMode.Default);
        if (dateTimeDisplayMode != value) {
            dateTimeDisplayMode = value;
            notifyPropertyChanged("dateTimeDisplayMode");
        }
        return this;
    }
    /** Returns the display format. */
    public String displayFormat() {
        return displayFormat;
    }
    /** Sets the display format. */
    public FieldDef setDisplayFormat(String value) {
        if (!Objects.equals(displayFormat, value)) {
            displayFormat = value;
            notifyPropertyChanged("displayFormat");
        }
        return this;
    }
    /** Returns the editing format. */
    public String editFormat() {
        return editFormat;
    }
    /** Sets the editing format. */
    public FieldDef setEditFormat(String value) {
        if (!Objects.equals(editFormat, value)) {
            editFormat = value;
            notifyPropertyChanged("editFormat");
        }
        return this;
    }
    /** Returns the preferred display width. */
    public int displayWidth() {
        return displayWidth;
    }
    /** Sets the preferred display width. */
    public FieldDef setDisplayWidth(int value) {
        value = Math.max(0, value);
        if (displayWidth != value) {
            displayWidth = value;
            notifyPropertyChanged("displayWidth");
        }
        return this;
    }
    /** Returns the registered lookup name. */
    public String lookupSource() {
        return lookupSource;
    }
    /** Sets the registered lookup name. */
    public FieldDef setLookupSource(String value) {
        if (!Objects.equals(lookupSource, value)) {
            lookupSource = value;
            notifyPropertyChanged("lookupSource");
        }
        return this;
    }
    /** Returns the registered locator name. */
    public String locator() {
        return locator;
    }
    /** Sets the registered locator name. */
    public FieldDef setLocator(String value) {
        if (!Objects.equals(locator, value)) {
            locator = value;
            notifyPropertyChanged("locator");
        }
        return this;
    }
    /** Returns the number of decimal places. */
    public int decimals() {
        return decimals;
    }
    /** Sets the number of decimal places. */
    public FieldDef setDecimals(int value) {
        if (decimals != value) {
            decimals = value;
            notifyPropertyChanged("decimals");
        }
        return this;
    }
    /** Returns the field hint. */
    public String toolTip() {
        return blank(toolTip) ? name() : toolTip;
    }
    /** Sets the field hint. */
    public FieldDef setToolTip(String value) {
        if (!Objects.equals(toolTip, value)) {
            toolTip = value;
            notifyPropertyChanged("toolTip");
        }
        return this;
    }

    //  ● Flags
    /** Returns a copy of the active flags. */
    @JsonIgnore
    public EnumSet<FieldFlags> flags() {
        return flags.clone();
    }
    /** Replaces the flags, treating None as zero. */
    public FieldDef setFlags(EnumSet<FieldFlags> value) {
        var next = value.clone();
        next.remove(FieldFlags.None);
        if (!flags.equals(next)) {
            flags = next;
            notifyStorageChange("flags");
        }
        return this;
    }
    /** Replaces the flags with the supplied values. */
    public FieldDef setFlags(FieldFlags... values) {
        return setFlags(flagSet(values));
    }
    /** Adds flags without removing any existing ones. */
    public FieldDef addFlags(EnumSet<FieldFlags> value) {
        var next = flags();
        next.addAll(value);
        return setFlags(next);
    }
    /** Adds the supplied flags. */
    public FieldDef addFlags(FieldFlags... values) {
        return addFlags(flagSet(values));
    }
    /** Selects a multiline editor in place of a large multiline editor. */
    public FieldDef setMemo() {
        var next = flags();
        next.remove(FieldFlags.LargeMemo);
        next.add(FieldFlags.Memo);
        return setFlags(next);
    }
    /** Selects a large multiline editor in place of a regular multiline editor. */
    public FieldDef setLargeMemo() {
        var next = flags();
        next.remove(FieldFlags.Memo);
        next.add(FieldFlags.LargeMemo);
        return setFlags(next);
    }

    //  ● Derived properties
    /** Returns whether the Required flag is set. */
    public boolean isRequired() {
        return flags.contains(FieldFlags.Required);
    }
    /** Returns whether the Hidden flag is set. */
    public boolean isHidden() {
        return flags.contains(FieldFlags.Hidden);
    }
    /** Returns whether the ReadOnly flag is set. */
    public boolean isReadOnly() {
        return flags.contains(FieldFlags.ReadOnly);
    }
    /** Returns whether the ReadOnlyUI flag is set. */
    public boolean isReadOnlyUI() {
        return flags.contains(FieldFlags.ReadOnlyUI);
    }
    /** Returns whether the ReadOnlyEdit flag is set. */
    public boolean isReadOnlyEdit() {
        return flags.contains(FieldFlags.ReadOnlyEdit);
    }
    /** Returns whether the Memo flag is set. */
    public boolean isMemo() {
        return flags.contains(FieldFlags.Memo);
    }
    /** Returns whether the LargeMemo flag is set. */
    public boolean isLargeMemo() {
        return flags.contains(FieldFlags.LargeMemo);
    }
    /** Returns whether the Image flag is set. */
    public boolean isImage() {
        return flags.contains(FieldFlags.Image);
    }
    /** Returns whether the ImagePath flag is set. */
    public boolean isImagePath() {
        return flags.contains(FieldFlags.ImagePath);
    }
    /** Returns whether the Extra flag is set. */
    public boolean isExtraField() {
        return flags.contains(FieldFlags.Extra);
    }
    /** Returns whether the ForeignKey flag is set. */
    public boolean isForeignKeyField() {
        return flags.contains(FieldFlags.ForeignKey);
    }
    /** Returns whether the field is visible. */
    public boolean isVisible() {
        return !isHidden();
    }
    /** Returns whether a lookup is configured. */
    public boolean isLookup() {
        return !blank(lookupSource);
    }
    /** Returns whether a locator is configured. */
    public boolean isLocator() {
        return !blank(locator);
    }
    /** Returns whether the logical type is an integer. */
    public boolean isInteger() {
        return dataType != null && dataType.isInteger();
    }
    /** Returns whether the type is floating-point or decimal. */
    public boolean isFloat() {
        return dataType != null && dataType.isFloat();
    }
    /** Returns whether the logical type is numeric. */
    public boolean isNumeric() {
        return dataType != null && dataType.isNumeric();
    }
    /** Returns whether the type is a date or date-time. */
    public boolean isDateTime() {
        return dataType != null && dataType.isDateTime();
    }
    /** Returns whether the type is a binary or text blob. */
    public boolean isBlob() {
        return dataType != null && dataType.isBlob();
    }
    /** Returns whether a generated control can bind to this field. */
    public boolean isBindable() {
        return isVisible() && dataType != null && dataType != DataFieldType.None && dataType != DataFieldType.Blob;
    }
    /** Returns whether the field represents a Boolean. */
    public boolean isBoolean() {
        return dataType == DataFieldType.Boolean || flags.contains(FieldFlags.Boolean);
    }
    /** Returns whether the field corresponds to a physical column. */
    public boolean isNativeField() {
        return !isExtraField() && blank(expression);
    }
    /** Returns whether generated writes must omit the field. */
    public boolean isNoInsertOrUpdate() {
        return flags.contains(FieldFlags.NoInsertUpdate) || !blank(expression);
    }

    //  ● JSON
    /** Resolves the title at runtime without persisting an implicit field name. */
    @Override
    @JsonIgnore
    public String titleKey() {
        return super.titleKey();
    }
    /** Assigns the title key through the base notification mechanism. */
    @Override
    @JsonIgnore
    public void setTitleKey(String value) {
        super.setTitleKey(value);
    }
    /** Returns the explicitly declared title key. */
    @JsonProperty("TitleKey")
    public String jsonTitleKey() {
        return assignedTitleKey;
    }
    /** Restores the explicit title key. */
    public void setJsonTitleKey(String value) {
        setTitleKey(value);
    }
    /** Allows the default JSON options to omit the normal presentation mode. */
    @JsonProperty("DateTimeDisplayMode")
    public DateTimeDisplayMode jsonDateTimeDisplayMode() {
        return dateTimeDisplayMode == DateTimeDisplayMode.Default ? null : dateTimeDisplayMode;
    }
    /** Restores the normal presentation when the property is absent. */
    public void setJsonDateTimeDisplayMode(DateTimeDisplayMode value) {
        setDateTimeDisplayMode(value);
    }
    /** Writes C# flag names in ascending bit order. */
    @JsonProperty("Flags")
    public String jsonFlags() {
        var names = new StringJoiner(", ").setEmptyValue("None");
        flags.forEach(flag -> names.add(flag.name()));
        return names.toString();
    }
    /** Reads comma-separated names and rejects unknown flags before updating the definition. */
    public void setJsonFlags(String value) {
        var result = EnumSet.noneOf(FieldFlags.class);
        if (value != null) {
            for (String part : value.split(",", -1)) {
                String name = part.strip();
                var flag = EnumSet.allOf(FieldFlags.class).stream().filter(item -> item.name().equalsIgnoreCase(name))
                        .findFirst().orElseThrow(() -> new IllegalArgumentException("Unknown field flag: " + name));
                result.add(flag);
            }
        }
        setFlags(result);
    }
}
