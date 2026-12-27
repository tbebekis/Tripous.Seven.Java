# Mini CRM

Mini CRM follows a customer through related contacts and activities. The customer form presents both collections as detail grids. Contacts and activities also have their own forms.

## Desktop application

The first target is a JavaFX application that connects directly to a database. The C# reference separates the data definitions and sample records in `MiniCrm.Lib`, the shared desktop window in `MiniCrm.Desktop`, and the startup and session logic in `MiniCrm.App`.

This directory currently contains the sample overview. There is no runnable Java module yet.
