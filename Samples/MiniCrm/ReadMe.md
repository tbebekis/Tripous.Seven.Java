# Mini CRM

Mini CRM follows a customer through related contacts and activities. The customer form presents both collections as detail grids. Contacts and activities also have their own forms.

## MiniCrm.Lib

The Maven module `minicrm-lib` contains the shared schema, example records, application settings, commands, account and session services, and four CRM modules. It depends on `tripous-data` and runs without JavaFX. Build it from the repository root with `mvn -pl :minicrm-lib -am install`.

A host derives from `AppDbBase` and initializes the database before calling `Registry.registerDescriptors()`. The activity list uses the selected provider to format contact names. Schema version 2 includes `AppUserSession` and `DataProtectionKey` for future web hosts.

An activity may omit its contact. When a contact is selected, it must belong to the activity customer. Changing the customer clears the previous selection. The module checks ownership inside the save transaction, including customer detail rows. A contact referenced by an activity cannot move to another customer.

## Desktop application

The first target is a JavaFX application that connects directly to a database. The C# reference separates the data definitions and sample records in `MiniCrm.Lib`, the shared desktop window in `MiniCrm.Desktop`, and the startup and session logic in `MiniCrm.App`.

The desktop host is a separate step. The shared library has no application entry point.
