/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package todo;

import java.sql.SQLException;

import tripous.Sys;
import tripous.data.Config;
import tripous.data.SelectDef;
import tripous.data.SqlFilterDef;
import tripous.data.SqlFilterDefs;
import tripous.desktop.fx.DataForm;
import tripous.desktop.fx.TripousDesktopException;

/** Applies the initial completion filter independently to each task form. */
public class ToDoForm extends DataForm {
    //  ● List filters
    /** Keeps the shared SELECT and any other open form untouched. */
    @Override
    protected SqlFilterDefs getSavedFilterValues(SelectDef select, SqlFilterDefs filters) {
        var result = new SqlFilterDefs();
        for (var filter : filters) {
            result.add((SqlFilterDef) filter.clone());
        }
        try {
            if (!Sys.toBoolean(Config.getValue("ToDo.ShowCompletedTasks"))) {
                result.get("IsDone").setValue(false);
            }
            return result;
        } catch (SQLException failure) {
            throw new TripousDesktopException(failure);
        }
    }
}
