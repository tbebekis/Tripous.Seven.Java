/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.data;

import tripous.DefList;

/** Ordered, named filter definitions for a SELECT. */
public class SqlFilterDefs extends DefList<SqlFilterDef> {
    //  ● Construction
    /** Creates an empty filter list. */
    public SqlFilterDefs() {
        super(SqlFilterDef.class);
    }

    //  ● Filter registration
    /** Adds a string equality filter on the named column using And. */
    public SqlFilterDef add(String name) {
        return add(name, null);
    }
    /** Adds a string equality filter using And. */
    public SqlFilterDef add(String name, String fieldName) {
        return add(name, fieldName, DataFieldType.String);
    }
    /** Adds a typed equality filter using And. */
    public SqlFilterDef add(String name, String fieldName, DataFieldType filterDataType) {
        return add(name, fieldName, filterDataType, BoolOp.And);
    }
    /** Adds a typed equality filter with the specified connecting operator. */
    public SqlFilterDef add(String name, String fieldName, DataFieldType filterDataType, BoolOp boolOp) {
        return add(name, fieldName, filterDataType, boolOp, ConditionOp.Equal);
    }
    /** Adds a filter using its name as the title key. */
    public SqlFilterDef add(String name, String fieldName, DataFieldType filterDataType, BoolOp boolOp,
                            ConditionOp conditionOp) {
        return add(name, fieldName, filterDataType, boolOp, conditionOp, null);
    }
    /** Creates, registers and returns a filter with an optional title key. */
    public SqlFilterDef add(String name, String fieldName, DataFieldType filterDataType, BoolOp boolOp,
                            ConditionOp conditionOp, String titleKey) {
        var filter = new SqlFilterDef();
        filter.setName(name);
        filter.setFieldName(fieldName).setFilterDataType(filterDataType).setBoolOp(boolOp).setConditionOp(conditionOp);
        filter.setTitleKey(titleKey);
        add(filter);
        return filter;
    }
}
