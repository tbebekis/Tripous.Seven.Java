# Hello Tripous

This first JavaFX demo shows a menu, a Tripous toolbar, a log, a status bar and an owned modal dialog. It runs without a database.

## Run

Use JDK 25 and Maven. From the repository root, build the local dependencies and start the application.

```bash
mvn -pl :hello-tripous -am install -DskipTests
mvn -pl :hello-tripous javafx:run
```

## Try it

1. A new profile starts in Dark. Choose Light in the toolbar and restart the demo. The theme is stored in `AppSettings.json` in the HelloTripous application folder.
2. Choose **File → Say Hello** and then try the same toolbar button. The log updates immediately. Close the message box to see the status change.
3. Choose **Open Dialog** or **Help → About**. Press Enter or Escape to close the dialog.
4. Drag either divider, choose **Edit → Clear Log**, then choose **File → Exit**.

## Code tour

- `Program` launches `App`, which installs the desktop exception handler and creates a `MainWindow` that extends `Stage`. It registers this window as the owner of Tripous dialogs and leaves the JavaFX primary stage unused.
- `MainWindow.fxml` defines the layout. `MainWindow` supplies itself as the controller before loading the file. Once the loader has populated the fields marked with `@FXML`, the Java code connects the menu and toolbar to the same actions.
- `AppSettings` loads and saves the theme with Tripous JSON. The selector starts listening after the initial theme has been applied.
- `AboutDialog` extends `DialogWindow` and loads `AboutDialog.fxml`. The Close button sets the modal result to `Ok`.
- `module-info.java` opens the controller package to the FXML loader and grants access to the public classes needed for startup, dialog construction and JSON persistence.
