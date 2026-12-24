/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.desktop.fx;

import javafx.scene.control.ComboBox;
import javafx.scene.control.Control;
import tripous.data.BoolOp;
import tripous.data.ConditionOp;
import tripous.data.SqlFilterDef;

/** Associates one SQL filter definition with the controls in a desktop filter panel. */
public class SqlFilterInfo {
    private SqlFilterDef filterDef;
    private Control control;
    private Control control2;
    private ComboBox<BoolOp> boolOpCombo;
    private ComboBox<ConditionOp> conditionOpCombo;
    private ComboBox<String> booleanValueCombo;

    //  ● Construction
    /** Creates an entry for the panel handler to populate. */
    public SqlFilterInfo() {
    }

    //  ● Properties
    /** Returns the source definition. */
    public SqlFilterDef filterDef() {
        return filterDef;
    }
    /** Sets the source definition. */
    public void setFilterDef(SqlFilterDef value) {
        filterDef = value;
    }
    /** Returns the first value editor. */
    public Control control() {
        return control;
    }
    /** Sets the first value editor. */
    public void setControl(Control value) {
        control = value;
    }
    /** Returns the upper bound editor. */
    public Control control2() {
        return control2;
    }
    /** Sets the upper bound editor. */
    public void setControl2(Control value) {
        control2 = value;
    }
    /** Returns the logical operator selector. */
    public ComboBox<BoolOp> boolOpCombo() {
        return boolOpCombo;
    }
    /** Sets the logical operator selector. */
    public void setBoolOpCombo(ComboBox<BoolOp> value) {
        boolOpCombo = value;
    }
    /** Returns the comparison selector. */
    public ComboBox<ConditionOp> conditionOpCombo() {
        return conditionOpCombo;
    }
    /** Sets the comparison selector. */
    public void setConditionOpCombo(ComboBox<ConditionOp> value) {
        conditionOpCombo = value;
    }
    /** Returns the Boolean selector, when applicable. */
    public ComboBox<String> booleanValueCombo() {
        return booleanValueCombo;
    }
    /** Sets the Boolean selector, when applicable. */
    public void setBooleanValueCombo(ComboBox<String> value) {
        booleanValueCombo = value;
    }
}
