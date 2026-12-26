/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package todo.data;

import java.util.EnumSet;

import todo.ToDoForm;
import tripous.UserLevel;
import tripous.data.BoolOp;
import tripous.data.ConditionOp;
import tripous.data.ConfigScope;
import tripous.data.ConfigValueKind;
import tripous.data.DataColumnType;
import tripous.data.DataFieldType;
import tripous.data.DataRegistry;
import tripous.data.FieldFlags;
import tripous.data.SystemDefs;
import tripous.desktop.fx.DesktopRegistry;

/** Describes the generated forms and their application settings. */
public class RegistryVersion1 extends RegistryVersion {
    //  ● Modules
    /** Makes the lookup editable from the workspace. */
    private void registerTodoStatusModule() {
        String sql = "select Id, Name, DisplayOrder, IsDone from TodoStatus order by DisplayOrder";
        var module = DataRegistry.addModule("TodoStatus", "Statuses", TodoStatusDataModule.class.getName(), sql, true);
        var select = module.selectList().getFirst();
        select.addFilter("Name", "Name", DataFieldType.String, BoolOp.And, ConditionOp.Contains);
        select.columnTypes().put("IsDone", EnumSet.of(DataColumnType.Boolean));
        var table = module.table();
        table.setName("TodoStatus");
        table.addIntegerId();
        table.addString("Name", 64, null, null, EnumSet.of(FieldFlags.Required));
        table.addInteger("DisplayOrder", null, null, EnumSet.of(FieldFlags.Required));
        table.addBoolean("IsDone");
    }
    /** Exposes the joined names to the outer WHERE clause on every provider. */
    private void registerTodoTaskModule() {
        String sql = """
                select Id, Title, Status, DueDate, Priority, IsDone, CreatedAt, UpdatedAt
                from (
                    select t.Id, t.Title, s.Name as Status, t.DueDate, t.Priority,
                           s.IsDone,
                           t.CreatedAt, t.UpdatedAt
                    from TodoTask t left join TodoStatus s on s.Id = t.TodoStatusId
                ) tasks
                order by case when IsDone <> 0 then 1 else 0 end, Priority desc, DueDate, Title
                """;
        var module = DataRegistry.addModule("TodoTask", "ToDo", ToDoDataModule.class.getName(), sql, true);
        var select = module.selectList().getFirst();
        select.addFilter("Title", "Title", DataFieldType.String, BoolOp.And, ConditionOp.Contains);
        select.addFilter("Status", "Status", DataFieldType.String, BoolOp.And, ConditionOp.Contains);
        select.addFilter("DueDate", "DueDate", DataFieldType.Date, BoolOp.And, ConditionOp.Between);
        select.columnTypes().put("IsDone", EnumSet.of(DataColumnType.Boolean));
        select.addFilter("IsDone", "IsDone", DataFieldType.Boolean);

        var table = module.table();
        table.setName("TodoTask");
        table.addId();
        table.addString("Title", 128, null, null, EnumSet.of(FieldFlags.Required));
        table.addString("Description", 4000, null, null, EnumSet.of(FieldFlags.Memo));
        table.addInteger("TodoStatusId", null, "Status", EnumSet.of(FieldFlags.Required)).setLookupSource("TodoStatus");
        table.addDate("DueDate");
        table.addDateTime("CompletedAt", null, null, EnumSet.of(FieldFlags.ReadOnlyUI, FieldFlags.ReadOnlyEdit));
        table.addInteger("Priority", null, null, EnumSet.of(FieldFlags.Required));
        var audit = EnumSet.of(FieldFlags.Required, FieldFlags.ReadOnlyUI, FieldFlags.ReadOnlyEdit);
        table.addDateTime("CreatedAt", null, null, audit);
        table.addDateTime("UpdatedAt", null, null, audit);
    }
    /** Registers a setting shared by all sessions of this database. */
    private void setting(String name, String title, ConfigValueKind kind, String value) {
        var property = DataRegistry.addConfigProperty("ToDo." + name);
        property.setTitleKey(title);
        property.setGroupName("ToDo").setSecurityLevel(UserLevel.None).setKind(kind).setDefaultValue(value)
                .setScopes(EnumSet.of(ConfigScope.System));
    }

    //  ● Registration
    /** Resolves status and system user keys to names. */
    @Override
    public void registerLookupSources() {
        for (String name : new String[]{"TodoStatus", "SYS_APP_USER"}) {
            DataRegistry.addLookup(name).setTableName(name).setForm(name).setValueField("Id").setDisplayField("Name");
        }
    }
    /** Registers system services and both application modules. */
    @Override
    public void registerModules() {
        SystemDefs.registerSysLogModule();
        SystemDefs.registerAppUsersModule();
        SystemDefs.registerConfigModule();
        registerTodoStatusModule();
        registerTodoTaskModule();
    }
    /** Uses a task form with configurable initial filters. */
    @Override
    public void registerForms() {
        DesktopRegistry.addForm("TodoStatus", "TodoStatus", null, "Statuses", "Modules");
        DesktopRegistry.addForm("TodoTask", "TodoTask", ToDoForm.class.getName(), "ToDo", "Modules");
    }
    /** Defines the settings available in Application Settings. */
    @Override
    public void registerConfigProperties() {
        setting("DefaultPriority", "Default ToDo Priority", ConfigValueKind.Integer, "1");
        setting("ShowCompletedTasks", "Show Completed Tasks", ConfigValueKind.Boolean, "true");
        setting("AutoOpenTaskList", "Auto Open Task List", ConfigValueKind.Boolean, "true");
    }
    /** Returns the descriptor version. */
    @Override
    public int versionNumber() {
        return 1;
    }
}
