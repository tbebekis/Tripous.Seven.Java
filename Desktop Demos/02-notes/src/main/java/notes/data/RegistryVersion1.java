/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package notes.data;

import java.util.EnumSet;

import tripous.data.BoolOp;
import tripous.data.ConditionOp;
import tripous.data.DataColumnType;
import tripous.data.DataFieldType;
import tripous.data.DataRegistry;
import tripous.data.FieldFlags;
import tripous.desktop.fx.DesktopRegistry;

/** Defines the list query, item fields and form for notes. */
public class RegistryVersion1 extends RegistryVersion {
    //  ● Registration
    /** Normalizes every nonzero pin value before sorting the list. */
    @Override
    public void registerModules() {
        String sql = """
                select Id, Title, CreatedAt, UpdatedAt,
                       case when IsPinned <> 0 then 1 else 0 end as IsPinned
                from Note
                order by IsPinned desc, UpdatedAt desc, Title
                """;
        var module = DataRegistry.addModule("Note", "Notes", NotesDataModule.class.getName(), sql, true);
        var select = module.selectList().get(0);
        select.columnTypes().put("IsPinned", EnumSet.of(DataColumnType.Boolean));
        select.addFilter("Title", "Title", DataFieldType.String, BoolOp.And, ConditionOp.Contains);
        select.addFilter("CreatedAt", "CreatedAt", DataFieldType.DateTime, BoolOp.And, ConditionOp.Between);

        var table = module.table();
        table.setName("Note");
        table.addId();
        table.addString("Title", 128, null, null, EnumSet.of(FieldFlags.Required));
        table.addString("Body", 4000, null, null, EnumSet.of(FieldFlags.Memo));
        var audit = EnumSet.of(FieldFlags.Required, FieldFlags.ReadOnlyUI, FieldFlags.ReadOnlyEdit);
        table.addDateTime("CreatedAt", null, null, audit);
        table.addDateTime("UpdatedAt", null, null, audit);
        table.addBoolean("IsPinned");
    }
    /** Lets the default DataForm and ItemPage generate the UI from the module. */
    @Override
    public void registerForms() {
        DesktopRegistry.addForm("Note", "Note", null, "Notes", "Samples");
    }
    /** Returns the descriptor version. */
    @Override
    public int versionNumber() {
        return 1;
    }
}
