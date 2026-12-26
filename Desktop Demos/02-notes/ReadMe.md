# Notes

Create, edit, pin and filter notes. The same form opens in a workspace tab and in an independent modal dialog.

## Run

Use JDK 25 and Maven. In IntelliJ IDEA, load the root Maven project and select the **Notes** run configuration. To launch from the repository root in a terminal, run the following commands.

```bash
mvn -pl :notes -am install -DskipTests
mvn -pl :notes javafx:run
```

On first launch, acknowledge the two messages about the default connection and the new SQLite database. **File → Application Folder** opens the application's data folder. On Linux this defaults to `~/.config/Tripous.Notes.Java`. The folder contains `DbConnections.json` and `notes.db3`, separate from the C# demo.

## Follow one note through the application

1. [AppHost](src/main/java/notes/apphost/AppHost.java) shows a maximized [StartupMainWindow](src/main/resources/notes/StartupMainWindow.fxml) to own the first dialogs. [AppHostStartup](src/main/java/notes/apphost/AppHostStartup.java) loads connections, provisions SQLite and applies the system and application schemas. File and database preparation run in the background. The independent main stage opens before the startup stage closes.
2. [SchemaVersion1](src/main/java/notes/data/SchemaVersion1.java) defines the Note table with provider-neutral SQL tokens. [Registry](src/main/java/notes/data/Registry.java) registers versions and resolves references. The startup code explicitly registers the module class with TypeStore.
3. [RegistryVersion1](src/main/java/notes/data/RegistryVersion1.java) defines the list query, filters, table fields and desktop form. The standard DataForm and ItemPage build the list and item editors from these definitions.
4. [NotesDataModule](src/main/java/notes/data/NotesDataModule.java) sets the pin default and maintains UTC timestamps. A new note starts with identical creation and update times. Opening an existing note for editing sets the update time. Save persists it.
5. [MainWindow](src/main/java/notes/MainWindow.java) loads [the layout](src/main/resources/notes/MainWindow.fxml) and connects events in Java. [AppHostCommands](src/main/java/notes/apphost/AppHostCommands.java) registers the actions. [AppHostUI](src/main/java/notes/apphost/AppHostUI.java) builds the command tree. Separate AppFormPagerHandler instances host the tree and the content tabs.

## Try it

1. Insert a note, enter a title and a multiline body, and save. Check the two read-only timestamps.
2. Add another note. Edit the first one, pin it and save. Pinned notes appear first. Any nonzero pin value counts as true.
3. Try the **Title** contains filter and the **Created At** date range. Open **Notes Modal** from the toolbar and compare the two views.
4. Change the theme, restart and verify that the notes and theme persist. Delete a disposable note.

The theme selector saves `Ui.Theme` in the System scope of `SYS_CONFIG`. A new profile starts in Dark. The `Ui.Language` setting accepts a culture code such as `en-US` or `el-GR`.
