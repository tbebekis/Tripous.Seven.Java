# MiniErp.Desktop.Common

The local and remote Mini ERP hosts share the JavaFX classes and FXML layouts in `minierp.desktop.common`.

- `MainWindow.configureUi()` accepts the host's commands and session callbacks.
- `SelectViewForm.Source` supplies the view definition and loads a table for the requested filters.
- `AppDashboardForm.Source` loads the dashboard tables in display order.

Each report loader gives the form ownership of fresh result tables. The host chooses how to load them. This module has no dependency on MiniErp.Lib.
