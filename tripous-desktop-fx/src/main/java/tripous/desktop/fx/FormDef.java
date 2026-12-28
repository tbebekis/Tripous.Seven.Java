/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.desktop.fx;

import tripous.AppUser;
import tripous.BaseDef;
import tripous.CommandDef;
import tripous.DefList;
import tripous.IDef;
import tripous.JsonIgnore;
import tripous.JsonProperty;
import tripous.Strings;
import tripous.TypeStore;
import tripous.UserLevel;
import tripous.data.ItemFactBoxDef;

import java.util.Objects;

/** Describes a desktop form, its module, access requirement and presentation classes. */
public class FormDef extends BaseDef {
    private String className;
    private String itemClassName;
    private String referenceMenuClassName;
    private String module;
    private String group;
    private boolean isReadOnly;
    private UserLevel securityLevel = UserLevel.None;
    private final DefList<ItemFactBoxDef> factBoxes = new DefList<>(ItemFactBoxDef.class);

    static {
        TypeStore.register(DataForm.class);
        TypeStore.register(SysAppUsersForm.class);
        TypeStore.register(SysLanguagesForm.class);
        TypeStore.register(ItemPage.class);
        TypeStore.register(ReferenceContextMenu.class);
        TypeStore.register(ItemInfoFactBoxControl.class);
        TypeStore.register(ItemStructureFactBoxControl.class);
    }

    //  ● Construction
    /** Creates an unrestricted form using the standard desktop classes. */
    public FormDef() {
    }

    //  ● FactBoxes
    /** Resolves a registered renderer even for a module opened without a form definition. */
    static ItemFactBoxControl createFactBoxControl(ItemFactBoxDef def) {
        return TypeStore.createInstance(def.desktopControlClassName(), ItemFactBoxControl.class);
    }

    //  ● Descriptor operations
    /** Creates an unbound instance of the registered data form on the JavaFX thread. */
    public DataForm create() {
        AppForm.checkFxThread();
        return TypeStore.createInstance(className(), DataForm.class);
    }
    /** Creates an independent reference menu of the registered desktop type. */
    public ReferenceContextMenu createReferenceContextMenu() {
        return TypeStore.createInstance(referenceMenuClassName(), ReferenceContextMenu.class);
    }
    /** Uses the desktop whitespace rules to distinguish a missing key from an explicit one. */
    @Override
    @JsonIgnore
    public boolean isTitleKeyEmpty() {
        return Strings.isBlank(assignedTitleKey);
    }
    /** Preserves explicit localization keys and generates a plural caption only from the form name. */
    @Override
    protected String getTitleKey() {
        if (!isTitleKeyEmpty()) {
            return assignedTitleKey;
        }
        var title = new StringBuilder();
        for (String word : Strings.splitToWordList(Strings.toPlural(name()))) {
            // A form name may already contain word separators.
            if (!title.isEmpty()) {
                char previous = title.charAt(title.length() - 1);
                if (!Character.isWhitespace(previous) && !Character.isSpaceChar(previous)) {
                    title.append(' ');
                }
            }
            title.append(word);
        }
        return title.toString();
    }
    /** Preserves the name-based module fallback when copying or clearing a definition. */
    @Override
    public void assign(IDef source) {
        super.assign(source);
        if (source instanceof FormDef form) {
            setModule(form.module);
        }
    }
    /** Copies the definition and its FactBoxes. */
    @Override
    public FormDef clone() {
        return (FormDef) super.clone();
    }

    //  ● Navigation
    /** Creates a synchronous command that targets this form. */
    public CommandDef createShowCommand() {
        return createShowCommand(null);
    }
    /** Creates a synchronous command with the form's title, access requirement and optional image. */
    public CommandDef createShowCommand(String imageFileName) {
        var command = new CommandDef();
        command.setName(name());
        command.setTitleKey(titleKey());
        return command.setForm(name()).setImageFileName(imageFileName).setSecurityLevel(securityLevel()).setSync(true);
    }
    /** Checks whether the user may open this form. */
    public boolean canAccess(AppUser user) {
        return UserLevel.canAccess(user, securityLevel());
    }

    //  ● Properties
    /** Returns the form class name. */
    public String className() {
        return className == null || className.isBlank() ? DataForm.class.getName() : className;
    }
    /** Sets the form class name. A blank value restores the default. */
    public FormDef setClassName(String value) {
        if (!Objects.equals(className, value)) {
            className = value;
            notifyPropertyChanged("className");
        }
        return this;
    }
    /** Returns the item page class name. */
    public String itemClassName() {
        return itemClassName == null || itemClassName.isBlank() ? ItemPage.class.getName() : itemClassName;
    }
    /** Sets the item page class name. A blank value restores the default. */
    public FormDef setItemClassName(String value) {
        if (!Objects.equals(itemClassName, value)) {
            itemClassName = value;
            notifyPropertyChanged("itemClassName");
        }
        return this;
    }
    /** Returns the reference menu class name. */
    public String referenceMenuClassName() {
        return referenceMenuClassName == null || referenceMenuClassName.isBlank() ? ReferenceContextMenu.class.getName() : referenceMenuClassName;
    }
    /** Sets the reference menu class name. A blank value restores the default. */
    public FormDef setReferenceMenuClassName(String value) {
        if (!Objects.equals(referenceMenuClassName, value)) {
            referenceMenuClassName = value;
            notifyPropertyChanged("referenceMenuClassName");
        }
        return this;
    }
    /** Returns the data module name. */
    public String module() {
        return module == null || module.isBlank() ? name() : module;
    }
    /** Sets the data module name. A blank value restores the default. */
    public FormDef setModule(String value) {
        if (!Objects.equals(module, value)) {
            module = value;
            notifyPropertyChanged("module");
        }
        return this;
    }
    /** Returns the navigation group name. */
    public String group() {
        return group == null || group.isBlank() ? "General Forms" : group;
    }
    /** Sets the navigation group name. A blank value restores the default. */
    public FormDef setGroup(String value) {
        if (!Objects.equals(group, value)) {
            group = value;
            notifyPropertyChanged("group");
        }
        return this;
    }
    /** Returns whether the form presents its data as read-only. */
    @JsonProperty("IsReadOnly")
    public boolean isReadOnly() {
        return isReadOnly;
    }
    /** Sets the presentation policy independently of module permissions. */
    @JsonProperty("IsReadOnly")
    public FormDef setReadOnly(boolean value) {
        if (isReadOnly != value) {
            isReadOnly = value;
            notifyPropertyChanged("isReadOnly");
        }
        return this;
    }
    /** Returns the level required to open the form. */
    public UserLevel securityLevel() {
        return securityLevel;
    }
    /** Sets the single required level. None allows anonymous access. */
    public FormDef setSecurityLevel(UserLevel value) {
        Objects.requireNonNull(value, "securityLevel");
        if (securityLevel != value) {
            securityLevel = value;
            notifyPropertyChanged("securityLevel");
        }
        return this;
    }
    /** Returns the live list of FactBoxes in presentation order. */
    @JsonProperty
    public DefList<ItemFactBoxDef> factBoxes() {
        return factBoxes;
    }
}
