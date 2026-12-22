/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.data;

/** Carries a named query filter with its operator names and untyped operands. */
public class JsonSelectFilter {
    private String selectName;
    private String name;
    private String boolOp;
    private String conditionOp;
    private Object value;
    private Object value2;

    //  ● Construction
    /** Creates an empty packet for JSON input. */
    public JsonSelectFilter() {
    }

    //  ● Properties
    /** Returns the query name. */
    public String selectName() {
        return selectName;
    }
    /** Sets the query name. */
    public void setSelectName(String value) {
        selectName = value;
    }
    /** Returns the name. */
    public String name() {
        return name;
    }
    /** Sets the name. */
    public void setName(String value) {
        name = value;
    }
    /** Returns the Boolean operator name. */
    public String boolOp() {
        return boolOp;
    }
    /** Sets the Boolean operator name. */
    public void setBoolOp(String value) {
        boolOp = value;
    }
    /** Returns the condition operator name. */
    public String conditionOp() {
        return conditionOp;
    }
    /** Sets the condition operator name. */
    public void setConditionOp(String value) {
        conditionOp = value;
    }
    /** Returns the first operand. */
    public Object value() {
        return value;
    }
    /** Sets the first operand. */
    public void setValue(Object value) {
        this.value = value;
    }
    /** Returns the second operand. */
    public Object value2() {
        return value2;
    }
    /** Sets the second operand. */
    public void setValue2(Object value) {
        value2 = value;
    }
}
