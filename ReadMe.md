# Tripous.Seven for Java

> This repository contains the companion source code for the forthcoming book **Data Entry and Business Applications - Beyond CRUD**.

<img src="Tripous.jpg" alt="The Tripous tripod logo" width="112" height="112">

Tripous.Seven is a **declarative Java framework for data-entry and business applications**. It follows the design of [Tripous.Seven for C#](https://github.com/tbebekis/Tripous.Seven).

Describe the tables, fields, relationships and list queries for a business record. Tripous uses those declarations to build JavaFX forms and generate the SQL that loads and saves the record and its details. Your application supplies the business rules, from checking a customer's contact details to posting an invoice.

The same data modules can run inside a desktop application or behind a Spring Boot HTTPS API. The data layer works directly with JDBC and supports six relational database engines.

[Run the first demo](#getting-started) · [Explore the samples](#samples-and-demos) · [Browse the libraries](#framework-libraries)

## Why Tripous?

Tripous takes its name from the tripod at Delphi, where the Pythia sat to deliver her oracles. Anyone who has ever wondered what a `SELECT` will return before running it may appreciate the connection.

## What can you build with Tripous?

- **Customer management** with contacts, activities and follow-up dates.
- **Sales and purchasing** with orders, deliveries, invoices, returns and credit notes.
- **Inventory and warehouse management** with stock movements, reservations, transfers and physical counts.
- **Accounting and finance** with journal entries, receipts, payments and reconciliation.
- **Reporting** with dashboards and filterable queries.

## MiniErp

Open a sales order, choose a customer and edit quantities and prices in the detail grid. Post the order to create a delivery note, then invoice the delivery. The [MiniErp business library](Samples/MiniErp/MiniErp.Lib/ReadMe.md) tracks which quantities have already been delivered and which remain available.

![A sales order with two product lines in MiniErp for JavaFX, using the Slate theme](MiniErpDesktop.png)

Try the same workflow in either configuration.

- [MiniErp.App](Samples/MiniErp/MiniErp.App/ReadMe.md) runs the business logic locally and connects directly to the database.
- [MiniErp.RemApp](Samples/MiniErp/MiniErp.RemApp/ReadMe.md) connects to [MiniErp.WebApi](Samples/MiniErp/MiniErp.WebApi/ReadMe.md) over HTTPS. The server owns the database connection, checks permissions and runs the business logic.

Both applications use the [same JavaFX workspace](Samples/MiniErp/MiniErp.Desktop.Common/ReadMe.md), dashboard and query views.

## How Tripous applications are built

### Declare the module and fields

A customer list needs only a few columns. Opening one customer can load the full record together with its contacts and activities. This abbreviated example from the [MiniCrm registry](Samples/MiniCrm/MiniCrm.Lib/src/main/java/minicrm/lib/RegistryVersion1.java) shows how the contacts belong to their customer.

```java
var module = DataRegistry.addModule("Customer", "Customers", AppDataModule.class.getName(),
        "select Id, Code, Name from Customer order by Name", true);

var customer = module.table();
customer.setName("Customer");
customer.addId();
customer.addString("Code", 40);
customer.addString("Name", 128, null, null, EnumSet.of(FieldFlags.Required));

var contact = customer.addDetail("Contact", "Id", "CustomerId");
contact.addId();
contact.addString("CustomerId", 40, null, null, EnumSet.of(FieldFlags.Required, FieldFlags.Hidden));
contact.addString("FirstName", 64);
contact.addString("LastName", 64);
```

The relationship links `Customer.Id` to `Contact.CustomerId`. The form can display the contacts in an editable grid while keeping the parent key hidden.

### Generate item SQL and control the list query

Tripous generates the SQL for loading, inserting, updating and deleting an item from its descriptors. The data module saves the master record and its details in one transaction. You write the list query, so you control the joins, projected columns and ordering independently of the edit form.

### Target six relational databases

The data layer includes providers for **SQLite, PostgreSQL, MySQL, Firebird, Microsoft SQL Server and Oracle**. Versioned schemas use tokens such as `@NVARCHAR(96)` and `@DATE_TIME`. Each provider translates them into its database dialect.

### Keep business rules in the data module

For example, [TradeDataModule](Samples/MiniErp/MiniErp.Lib/src/main/java/minierp/lib/TradeDataModule.java) calculates line amounts and checks document transformations. A JavaFX form can request a preview before the user saves. The module checks the quantities again when the document is saved.

## Framework libraries

| Maven module | Responsibility |
| --- | --- |
| [tripous](tripous/) | Core types, registries, commands, localization, configuration and shared icons |
| [tripous-data](tripous-data/) | JDBC providers, schemas, in-memory tables, data modules and descriptors |
| [tripous-logging](tripous-logging/) | Logging, log entries and file listeners |
| [tripous-data-logging](tripous-data-logging/) | Database logging for the system log |
| [tripous-remoteops](tripous-remoteops/) | Request and response contracts and operations shared by remote hosts |
| [tripous-web](tripous-web/ReadMe.md) | Spring MVC view support for browser applications |
| [tripous-desktop-fx](tripous-desktop-fx/) | JavaFX forms, bindings, dialogs, commands, themes and [grid navigation](tripous-desktop-fx/grid-navigation-spec.md) |

## Samples and demos

| Start here | What to explore |
| --- | --- |
| [Customer Demo](Demos/tripous-desktop-demo/) | In-memory editing, sorting, filtering, master-detail binding and undoing changes |
| [Desktop Demos](Desktop%20Demos/ReadMe.md) | Hello Tripous, Notes, ToDo and Password Manager |
| [MiniCrm](Samples/MiniCrm/ReadMe.md) | Customers, contacts and activities in a [local app](Samples/MiniCrm/ReadMe.md#minicrmapp) or a [remote client](Samples/MiniCrm/MiniCrm.RemApp/ReadMe.md) with its [Web API](Samples/MiniCrm/MiniCrm.WebApi/ReadMe.md). A [web app preview](Samples/MiniCrm/MiniCrm.WebApp/ReadMe.md) is also available. |
| [MiniErp](Samples/MiniErp/) | Commercial documents, inventory, finance, accounting, fixed assets and reporting |

See the [samples guide](Samples/ReadMe.md) for shared setup and session handling. The [earlier Java reference](https://github.com/tbebekis/Tripous.Seven.Java/blob/84a52941df40174256d05d1e6b43ad237d3bbe73/ReadMe.md) preserves the detailed API examples and database test instructions for that revision.

## Repository layout

```text
tripous/                 Core library
tripous-*/               Data, logging, remote operations, web and JavaFX libraries
Demos/                   Customer Demo
Desktop Demos/           Four small JavaFX applications
Samples/
    MiniCrm/             Local client, remote client, Web API and web app preview
    MiniErp/             Local client, remote client and Web API
    Shared/              Common sample services
    SharedWeb/           Spring Boot support for the sample APIs
Scripts/                 Desktop packaging and Linux test scripts
Tests/                   Framework and sample tests
pom.xml                  Root Maven project
```

## TripousJS

[TripousJS](https://github.com/tbebekis/TripousJS) provides browser controls, data binding and the WebDesk workspace. The [MVC test host](tripous-web/ReadMe.md) renders a JTE page and loads TripousJS from a Maven Central dependency. You can build and run it without a TripousJS checkout.

## Getting started

Use **JDK 25** and **Maven**. Run `mvn -version` to confirm that Maven uses JDK 25. Run the following commands from the repository root.

### Run the Customer Demo

```bash
mvn -pl :tripous-desktop-demo -am install -DskipTests
mvn -pl :tripous-desktop-demo javafx:run
```

Select a customer and watch the contacts grid change. Edit a value, move to another field and revert the changes. The demo keeps its records in memory.

In IntelliJ IDEA, open the root `pom.xml` as a Maven project, select JDK 25 and run **Customer Demo**.

### Run MiniErp with SQLite

```bash
mvn -pl :minierp-app -am package -DskipTests -Dminierp.run=true
```

Accept the suggested SQLite database, create the first administrator and choose **Yes** to install sample data. Restart the application with the same command, sign in and open **Sales → Sales Orders**. Use a separate database for each sample and for the C# and Java editions.

For remote access, follow the development HTTPS setup for [MiniCrm](Samples/MiniCrm/MiniCrm.WebApi/ReadMe.md#local-development) or [MiniErp](Samples/MiniErp/MiniErp.WebApi/ReadMe.md#development). In IntelliJ IDEA, **Mini CRM Remote** and **Mini ERP Remote** each start the API and its JavaFX client together.

### Automated tests

```bash
mvn clean verify
```

For the JavaFX integration tests, run the following command in a graphical desktop session.

```bash
mvn -Pjavafx-integration clean verify
```

On Linux, [Scripts/test-javafx-xvfb.sh](Scripts/test-javafx-xvfb.sh) runs the desktop test module and its dependencies in a private Xvfb session with Metacity.

## License

Tripous.Seven for Java is available under the [MIT License](LICENSE).
