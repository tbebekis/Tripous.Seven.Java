# Mini CRM

Mini CRM follows a customer through related contacts and activities. The customer form presents both collections as detail grids. Contacts and activities also have their own forms.

## MiniCrm.Lib

The Maven module `minicrm-lib` contains the shared schema, example records, application settings, commands, account and session services, and four CRM modules. It depends on `tripous-data` and `samples-shared` and runs without JavaFX or Spring. Build it from the repository root with `mvn -pl :minicrm-lib -am install`.

A host derives from `AppDbBase` and initializes the database before calling `Registry.registerDescriptors()`. The activity list uses the selected provider to format contact names. All hosts use schema version 1, including `AppUserSession`, its foreign key and three indexes, and `DataProtectionKey`.

Use a fresh sample database for this revision. A database already marked version 1 without the session tables will skip their creation. There is no automatic migration or downgrade from the earlier version 2 layout.

An activity may omit its contact. When a contact is selected, it must belong to the activity customer. Changing the customer clears the previous selection. The module checks ownership inside the save transaction, including customer detail rows. A contact referenced by an activity cannot move to another customer.

## MiniCrm.Desktop

The `minicrm-desktop` module provides the JavaFX [MainWindow](MiniCrm.Desktop/src/main/java/minicrm/desktop/MainWindow.java) and its [FXML layout](MiniCrm.Desktop/src/main/resources/minicrm/desktop/MainWindow.fxml). Build it from the repository root with `mvn -pl :minicrm-desktop -am install`.

Each desktop host creates a new window for the signed-in session. Call `updateSessionStatus()` and `configureUi()` before `show()`. The window creates the toolbar and passes its theme selector and two pager handlers to the host on first opening. The host supplies commands, user preferences and form data sources. This allows the local and remote applications to use the same window.

## MiniCrm.App

Build the local JavaFX host from the repository root with `mvn -pl :minicrm-app -am install`. Launch it with `mvn -pl :minicrm-app javafx:run`. After sign-in the shared main window shows the commands available to the current account. Select Customers, Contacts or Activities in the CRM group to open a tab. Selecting an open form returns to its tab. Password changes and administrative resets revoke the affected account’s remote sessions in the same transaction.

The default build uses the `Tripous.MiniCrm.Java` application folder. Confirm the suggested SQLite database or configure another provider. Startup saves the connection after schema preparation succeeds. To select an existing SQLite file for one process, set `TRIPOUS_MINI_CRM_JAVA_CONNECTION` to its path. An empty account table requires creation of the first administrator. Subsequent launches require credentials and allow three attempts.

For a disposable development database, run `mvn -Pdevelopment -pl :minicrm-app compile javafx:run` after installing the dependencies. This profile enables `Sys.debugMode()` for detailed error reports. The regular build disables it. The development profile uses `Tripous.MiniCrm.Java.Development` and writes its JAR under `target/development`. Do not point it at a production database. With the system setting `UseUsers` left at its development default of `false`, the sample signs in the only active user or the active account named by `TRIPOUS_MINI_CRM_DEBUG_USER`. Otherwise it prompts for credentials. The development JAR is excluded from installation and deployment.

## MiniCrm.WebApp

[MiniCrm.WebApp](MiniCrm.WebApp/ReadMe.md) provides the HTTPS preview of the direct browser application. It runs Spring Boot MVC with precompiled JTE views and TripousJS.

## MiniCrm.WebApi

[MiniCrm.WebApi](MiniCrm.WebApi/ReadMe.md) is the Spring Boot HTTPS host for the remote clients. The host prepares the database and reports setup status on its home page. It issues session tokens and executes remote operations.

## MiniCrm.RemClient

[MiniCrm.RemClient](MiniCrm.RemClient/ReadMe.md) provides the asynchronous HTTPS client shared by remote hosts. It depends on Tripous.RemoteOps and runs without JavaFX or Spring.

## MiniCrm.RemApp

[MiniCrm.RemApp](MiniCrm.RemApp/ReadMe.md) signs in to the HTTPS API and opens the shared JavaFX window. Select **Mini CRM Remote** in IntelliJ to launch both development processes. The session registry supplies the command tree, toolbar, forms and references.

`DataModuleRemClient` exchanges module packets through a signed-in WebApiClient. `RemoteFormDataModule` supplies stable list and item tables to a form. It validates the complete item tree before replacing rows, keeps edits on failed commits and checks the selected parent again when detail defaults arrive.

Run `mvn -Pjavafx-integration -pl :minicrm-webapi -am test` with a graphical session to exercise these classes against a temporary HTTPS server and SQLite database. The test adds a version column only to the disposable customer table to simulate two competing edits.
