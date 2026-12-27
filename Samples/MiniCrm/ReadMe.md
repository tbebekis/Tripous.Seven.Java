# Mini CRM

Mini CRM follows a customer through related contacts and activities. The customer form presents both collections as detail grids. Contacts and activities also have their own forms.

## MiniCrm.Lib

The Maven module `minicrm-lib` contains the shared schema, example records, application settings, commands, account and session services, and four CRM modules. It depends on `tripous-data` and runs without JavaFX. Build it from the repository root with `mvn -pl :minicrm-lib -am install`.

A host derives from `AppDbBase` and initializes the database before calling `Registry.registerDescriptors()`. The activity list uses the selected provider to format contact names. Schema version 2 includes `AppUserSession` and `DataProtectionKey` for future web hosts.

An activity may omit its contact. When a contact is selected, it must belong to the activity customer. Changing the customer clears the previous selection. The module checks ownership inside the save transaction, including customer detail rows. A contact referenced by an activity cannot move to another customer.

## MiniCrm.Desktop

The `minicrm-desktop` module provides the JavaFX [MainWindow](MiniCrm.Desktop/src/main/java/minicrm/desktop/MainWindow.java) and its [FXML layout](MiniCrm.Desktop/src/main/resources/minicrm/desktop/MainWindow.fxml). Build it from the repository root with `mvn -pl :minicrm-desktop -am install`.

Each desktop host creates a new window for the signed-in session. Call `updateSessionStatus()` and `configureUi()` before `show()`. The window creates the toolbar and passes its theme selector and two pager handlers to the host on first opening. The host supplies commands, user preferences and form data sources. This allows the local and remote applications to use the same window.

## MiniCrm.App

Build the local JavaFX host from the repository root with `mvn -pl :minicrm-app -am install`. Launch it with `mvn -pl :minicrm-app javafx:run`. After sign-in the shared main window shows the commands available to the current account. Select Customers, Contacts or Activities in the CRM group to open a tab. Selecting an open form returns to its tab. Password changes and administrative resets revoke the affected account’s remote sessions in the same transaction.

The default build uses the `Tripous.MiniCrm.Java` application folder. Confirm the suggested SQLite database or configure another provider. Startup saves the connection after schema preparation succeeds. To select an existing SQLite file for one process, set `TRIPOUS_MINI_CRM_JAVA_CONNECTION` to its path. An empty account table requires creation of the first administrator. Subsequent launches require credentials and allow three attempts.

For a disposable development database, run `mvn -Pdevelopment -pl :minicrm-app compile javafx:run` after installing the dependencies. This profile enables `Sys.debugMode()` for detailed error reports. The regular build disables it. The development profile uses `Tripous.MiniCrm.Java.Development` and writes its JAR under `target/development`. Do not point it at a production database. With the system setting `UseUsers` left at its development default of `false`, the sample signs in the only active user or the active account named by `TRIPOUS_MINI_CRM_DEBUG_USER`. Otherwise it prompts for credentials. The development JAR is excluded from installation and deployment.

## MiniCrm.WebApi

[MiniCrm.WebApi](MiniCrm.WebApi/ReadMe.md) is the Spring Boot HTTPS host for the remote clients. The initial host exposes the service page and readiness probe. Database setup, sessions and remote routes follow separately.
