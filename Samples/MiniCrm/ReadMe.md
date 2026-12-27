# Mini CRM

Mini CRM follows a customer through related contacts and activities. The customer form presents both collections as detail grids. Contacts and activities also have their own forms.

## MiniCrm.Lib

The Maven module `minicrm-lib` contains the shared schema, example records, application settings, commands, account and session services, and four CRM modules. It depends on `tripous-data` and runs without JavaFX. Build it from the repository root with `mvn -pl :minicrm-lib -am install`.

A host derives from `AppDbBase` and initializes the database before calling `Registry.registerDescriptors()`. The activity list uses the selected provider to format contact names. Schema version 2 includes `AppUserSession` and `DataProtectionKey` for future web hosts.

An activity may omit its contact. When a contact is selected, it must belong to the activity customer. Changing the customer clears the previous selection. The module checks ownership inside the save transaction, including customer detail rows. A contact referenced by an activity cannot move to another customer.

## MiniCrm.Desktop

The `minicrm-desktop` module provides the JavaFX [MainWindow](MiniCrm.Desktop/src/main/java/minicrm/desktop/MainWindow.java) and its [FXML layout](MiniCrm.Desktop/src/main/resources/minicrm/desktop/MainWindow.fxml). Build it from the repository root with `mvn -pl :minicrm-desktop -am install`.

Each desktop host creates a new window for the signed-in session. Call `updateSessionStatus()` and `configureUi()` before `show()`. The window creates the toolbar and passes its theme selector and two pager handlers to the host on first opening. The host supplies commands, user preferences and form data sources. This allows the local and remote applications to use the same window.

Both modules are libraries. The runnable desktop host is a separate step.
