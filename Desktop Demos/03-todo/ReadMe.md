# ToDo

Manage tasks in a workspace tab or a modal dialog. This demo builds on [Notes](../02-notes/ReadMe.md) and adds an editable lookup, application settings and SQL logging.

## Run

Load the root Maven project in IntelliJ IDEA with JDK 25 and run **ToDo**. From the repository root you can also use Maven.

```bash
mvn -pl :todo -am install -DskipTests
mvn -pl :todo javafx:run
```

On first launch, acknowledge the connection and database notices. **File → Application Folder** opens the folder containing `DbConnections.json` and `todo.db3`. On Linux the default is `~/.config/Tripous.ToDo.Java`. The demo uses its own SQLite database.

## Try it

1. Insert a task. Set a title, description and due date. The new task starts with the seeded **Open** status and the configured priority.
2. Save it as **Done**. Check **Completed At**. Editing the description keeps this time. Returning to **In Progress** clears it.
3. Open **Modules → Statuses** and create a status with **Is Done** checked. Assign it to a task. You can rename or reorder that status, but changing its completion flag is blocked while any task uses it.
4. In **General → Application Settings**, turn off **Show Completed Tasks**. Open **ToDo Modal**. The initial **Is Done** filter now selects unfinished tasks. Clear the filter and refresh to see all tasks. Changing the setting leaves existing forms alone.
5. Change **Default ToDo Priority** for new tasks or turn off **Auto Open Task List** for the next launch. **Log Sql** toggles SQL statement logging. **ConnectionInfo** edits the current connection in memory only.

## Follow the code

- [SchemaVersion1](src/main/java/todo/data/SchemaVersion1.java) creates and seeds the status table. [RegistryVersion1](src/main/java/todo/data/RegistryVersion1.java) registers the lookup, forms, list queries and settings.
- [ToDoForm](src/main/java/todo/ToDoForm.java) sets the initial filter on a copy of the definitions for each form.
- [ToDoDataModule](src/main/java/todo/data/ToDoDataModule.java) reads the selected status in the save transaction. [TodoStatusDataModule](src/main/java/todo/data/TodoStatusDataModule.java) protects the completion flag of referenced statuses. The task list reads this flag through a join.
