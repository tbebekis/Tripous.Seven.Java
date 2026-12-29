# Tripous.Seven for Java

> This repository contains the companion source code for the forthcoming book **Data Entry and Business Applications - Beyond CRUD**.

<img src="Tripous.jpg" alt="The Tripous tripod logo" width="112" height="112">

Tripous.Seven for Java is a framework for **data-entry and business applications**. The Java implementation is under development. It follows the declarative approach of [Tripous.Seven for C#](https://github.com/tbebekis/Tripous.Seven) and draws on TripousJS.

Developers describe tables, columns, constraints and master-detail relationships in Java. In the **JavaFX Customer Demo**, selecting a customer updates the bound editors and filters the contacts grid. The in-memory data model tracks changes so the user can accept or revert edits across related records.

The Java data layer includes connection adapters and JDBC runtime drivers for SQLite, PostgreSQL, MySQL, Firebird, SQL Server and Oracle. All six SQL providers are available through `SqlProviders`. The demo currently works in memory.

On JDK 25, allow the SQLite driver to load its native library with `--enable-native-access=org.xerial.sqlitejdbc` on the module path or `--enable-native-access=ALL-UNNAMED` on the class path.

The SQLite provider enables foreign keys on every new connection, including
saved connections with no explicit setting. To opt out for a connection,
use `Database=example.db;Foreign Keys=False` or `foreign_keys=false`.
Explicit connection properties take precedence over JDBC URL options.
Use `PRAGMA foreign_key_check` to identify existing violations. Enabling
enforcement does not repair earlier data.

## Altering tables

The provider generates SQL and the store executes it. Pass trusted SQL for
column definitions and default expressions, including any required quotes.

```java
var provider = connectionInfo.getSqlProvider();
var store = new SqlStore(connectionInfo);
if (provider.supportsAlterTableType(AlterTableType.ColumnAddOrDrop)) {
    store.execSql(provider.addColumnSql("items", "notes @NBLOB_TEXT"));
    connectionInfo.schema().reload();
}
```

PostgreSQL, Firebird, MySQL, SQL Server and Oracle support all seven direct
alteration categories in `AlterTableType`. For PostgreSQL, supply the exact catalog spelling of each
identifier, usually lowercase for unquoted names. Firebird uses uppercase
for regular identifiers. Pass the same transaction context to each
`execSql` call to group statements on databases with transactional DDL,
then refresh metadata after commit.

MySQL commits `ALTER TABLE` implicitly. Its `MODIFY COLUMN` replaces the column
definition. When changing length, supply the nullability and default to retain.
When changing nullability, include the default and other attributes to retain
in the type declaration.

SQL Server requires the type and nullability together for `ALTER COLUMN`.
Defaults are separate constraints. Call `dropColumnDefaultSql()` before
replacing a default. It looks up the constraint by table and column and
does nothing when no default exists.

Oracle commits DDL implicitly. Keep schema changes separate from pending
application writes. Oracle uses `MODIFY` to change the type, nullability or
default independently. Removing a default sets it to `DEFAULT NULL`.

SQLite supports column addition, removal and renaming. Direct changes to
`NOT NULL` require SQLite 3.53.0 or later. The provider checks the engine
using an in-memory connection on first use of its alteration capabilities.
Fill existing nulls before setting `NOT NULL`. Unsupported operations throw
`UnsupportedOperationException` without rebuilding the table. Standalone
indexes are independent of the table alteration flags.

## Protecting column values

Call `column.setReadOnly(true)` to protect a column. You can still supply
initial values on a detached row or load rows from SQL. Once the row belongs
to the table, assigning even the current value throws `ReadOnlyException`.
Exclude protected columns when calling `fromObject()` or `copyFromRow()`
on an attached row. Loading mode keeps this check active for ordinary edits.
`rejectChanges()` can still restore the original values.

## Column display metadata

Set `col.extendedProperties().put("IsCheckBox", true)` to request a check
box. `col.isCheckBox()` reads only this Boolean flag. A renderer can also
consider the column's Java type and the `DataColumnType.Boolean` flag
independently. Schema copies retain the setting in a separate metadata map.

`AggregateType` describes a requested column summary. Its `value()` and
`fromValue(int)` methods map `None`, `Sum`, `Avg`, `Count`, `Min` and `Max`
to IDs 0 through 5 in that order. The enum performs no calculations.

## Loading dashboard tables

Implement `DashboardBase.load()` to return named tables in display order.
Use `List.copyOf(tables)` to return an unmodifiable list. If loading fails,
the implementation closes any tables it has already created. After a
successful load, the caller owns the tables and closes them after use.

```java
var tables = dashboard.load();
try {
    for (var tbl : tables) {
        System.out.println(tbl.name() + " (" + tbl.rowCount() + ")");
    }
} finally {
    tables.forEach(DataTable::close);
}
```

## Working with data views

Call `tbl.defaultView()` to share a view between controls. Call
`tbl.createDataView()` when a view needs its own current row, filter,
or sort order. Callers can close independent views early. Closing the table closes all
of its views, and accessing a closed view throws `IllegalStateException`.

### Activating master-detail views

Each `MemTable` starts with its details inactive. Attaching a table registers
the relationship. To filter the detail views by the current master row,
activate the root once after building the tree.

```java
tblContacts.setMasterField("Id");
tblContacts.setDetailField("CustomerId");
tblCustomers.addDetail(tblContacts);
tblCustomers.setDetailsActive(true);
```

Use `details()` to manage direct relationships and `getDetails()` for an
immutable snapshot. Iterating over `details()` also uses a snapshot in
registration order. `removeDetail(tblContacts)` throws if the table is
not a direct detail. `details().clear()` disconnects direct details in
reverse order and preserves their rows and subtrees.

The key and master fields default to `Id`. Each detail must explicitly
declare its child fields, even when the child column is also named `Id`.
Use `setDetailFields(...)` for a composite mapping, in master field order.
For a single pair, `details().add(tblContacts, colId, colCustomerId)`
also supplies the mapping. A detail `TableDef` requires a `detailField`.
An unassigned `DetailField` in a JSON table defaults to an empty string.

Named relations can be registered before the columns exist. The first
activation checks every mapping in the subtree before applying filters.
Adding a branch to an active master checks the branch immediately.
Call `tblContacts.validateRelationSchema()` to check a single attached
detail before activation.
New detail rows and explicit child lookups still use the key mapping
when filtering is inactive. Before removing any row, `deleteDetailRows()`
checks all descendant mappings, including branches without matching rows.

Each `setDetailsActive(true)` requires a matching `setDetailsActive(false)`.
The first activation acquires one level on each direct detail. The last
release removes the master filter and releases that level, preserving
independently activated branches, user filters and sort orders.

For a relation with any string component, configure the master's locale and
case sensitivity before activation. Activation propagates these settings.
To change them later, deactivate and reactivate all affected levels,
including independently active branches. Activation checks inherited
settings before changing any activation count. A comparison mismatch
raises an exception on relation use, including `getChildRows()` and
`deleteDetailRows()`. Neither operation changes the detail's settings.
An inherited key keeps its exact value, including whitespace, even when
the detail generates GUIDs for new keys.

### Filtering the MemTable work view

Use `setUserRowFilter()` on a `MemTable` to restrict the rows displayed
by its work view. The master relationship maintains `detailRowFilter()`.
For example, with customer 15 selected, the following assignment retains
only that customer's qualifying orders.

```java
tblOrders.setUserRowFilter("Amount > 100 OR IsUrgent <> 0");
String combined = tblOrders.dataView().rowFilter();
// ([CustomerId] = 15) AND (Amount > 100 OR IsUrgent <> 0)
```

The two properties preserve the supplied text and map null to an empty
string. The combined expression trims both parts and omits blank parts.
Use `setUserRowFilter("")` to remove only the application filter.
`setDetailRowFilter()` is public for compatibility. Changes to the current
master can replace its value. Setting `dataView().setRowFilter()` directly
bypasses the combined expression and can expose rows from other masters.

A rejected filter assignment leaves the previous criteria and selection in
place. A committed master change updates its details even when a detail
would veto an independent navigation request. `masterRowChanged()` refreshes
the detail from the selected master without navigating the master.
Deactivation and detachment remove the relation restriction and keep the
user filter and sort order. Schema replacement clears both criteria.

An absent current master produces `1 = 0`. A selected master with a null
key component produces `IS NULL` for that component. Composite conditions
join all key comparisons with `AND`. New detail rows still require a
complete master key.

`tblOrders.getChildRows(customerRow)` evaluates the same relation expression
against all active orders in table order, even while the relation is
inactive. The requested customer need not be current. The lookup leaves
both views untouched and includes rows hidden by a user filter.
`deleteDetailRows()` uses that lookup recursively, deleting descendants
before their parents while retaining the supplied master row.

### Suspending notifications

During `MemTable.setEventsDisabled(true)`, the work view returned by
`dataView()` keeps the current row and active master-detail relations
in sync. You can add a master and its details before resuming notifications.
Always pair the call with `setEventsDisabled(false)` in a `finally` block.
Nested suspensions publish the final changes when the outer suspension ends.
For bulk loading, use `beginDataLoad()` and `endDataLoad()` to defer work
view synchronization until the rows are ready.

The project uses JDK 25, Maven, and JavaFX.

## Building a connection string

Use the provider to create Tripous text for a new connection. The adapter
quotes values and handles server-specific options.

```java
var provider = SqlProviders.postgreSql();
var info = new DbConnectionInfo();
info.setName("Sales");
info.setDbServerType(provider.serverType());
info.setConnectionString(provider.createConnectionString("localhost", "Sales", userName, password));
```

For an explicit edit, call `adapter.parse(text)`, edit the returned
`DbConProps`, then call `adapter.toConnectionString(props)`. This writes
standard names, keeps additional driver options and preserves opaque Oracle
sources as `Data Source`. Null values are omitted and empty strings are kept.
The output can contain credentials. Keep it out of logs.

## Reading several rows for update

`SqlProvider.selectRowsForUpdateSql()` builds a query for a nonempty
list of fields and a positive number of keys. Bind `Key0`, `Key1` and so
on with `SqlParams`. Include the key in the projection to match results
by value. The database can return rows in any order and omit missing keys.

```java
String sql = info.getSqlProvider().selectRowsForUpdateSql(
        "Detail", "Id", List.of("Id", "ParentId"), 2);
var params = new SqlParams().add("Key0", 10).add("Key1", 20);
try (var transaction = store.beginTransactionContext()) {
    try (var tbl = store.select(transaction, sql, params)) {
        // Check the returned rows and perform related writes in this transaction.
    }
    transaction.commit();
}
```

SQL Server uses `UPDLOCK, ROWLOCK`, Firebird uses `WITH LOCK`, and
PostgreSQL, MySQL and Oracle use `FOR UPDATE`. A competing writer may
wait or receive a conflict. Finish the transaction to release its locks.

SQLite uses a plain SELECT and keeps the configured transaction mode.
A deferred read takes no row lock. Another connection can start writing
before the reader attempts its own update. If upgrading the read fails
with `SQLITE_BUSY` or `SQLITE_BUSY_SNAPSHOT`, roll back before retrying
the whole operation.

## Localizing display text

Install an `ILocalizer` with `Texts.setCurrent(localizer)`. Pass null to
use fallback text alone. The historical methods `Texts.L()` and `Texts.GS()`
look up the original resource key in the current UI language.

```java
String caption = Texts.L("CustomerVATNumber");
String action = Texts.GS("SaveOrder", "Save this order");
String translated = Texts.L(languageId, "SaveOrder", "Save this order");
```

The three-argument overload takes a language identifier. With no explicit
fallback, the default `splitKeys` setting turns `CustomerVATNumber` into
"Customer VAT Number". Call `Texts.setSplitKeys(false)` to disable word
splitting. Double underscores still become spaces in the displayed text.

`BaseDef.title()` resolves the current title key on each call. Joined fields
without an explicit title key use `Alias__FieldName` in
`TableDef.findAnyFieldTitle()`. A SELECT display label becomes the JSON
column's `TitleKey`, and its translation becomes `Title` when the packet
is created.

### Using system language and resource tables

After applying the system schema and populating the languages, install a
localizer for the translation database.

```java
var localizer = new SysStrResLocalizer(store);
Texts.setCurrent(localizer);
```

The default constructor reads the JVM display locale on each implicit
lookup. For a shared localizer, pass a `Supplier<String>` as the second
argument to read the calling session's UI culture, for example `el-GR`.
The localizer captures the configured table names at construction and
loads languages and resources together on first use.

Automatic language selection looks for an active language with an
exact culture match, then tries the base code, the default language and
English. An explicit language ID looks up the corresponding resources
directly. A missing or blank translation falls back to English, then
to the supplied default or the key.

By default, a missing English entry is inserted when an active English
language exists. Call `setAutoInsertMissingKeys(false)` for read-only
use. When another connection inserts the same key first, the localizer
rolls back and reads the committed English value in a new transaction.
If the pair is still missing, it reports the duplicate. SQL failures
retain their cause in a `TripousRuntimeException`.

`getResources(cultureName)` returns an independent case-insensitive map
of effective translations without creating entries. Call `markDirty()`
on each affected localizer after an external edit. The next lookup reloads
both tables.

### Editing translations

`ResourceTranslationService.load(store)` returns a `ResourceTranslations`
table with a read-only `ResKey` and one column per active language.
Default languages appear first, then languages are ordered by code.
Each `Lang_1`, `Lang_2` and subsequent column carries `LanguageId` and
`IsEnglish` in its extended properties. English source columns are
read-only in the editor. Missing translations remain null so the editor
can distinguish them from stored text.

Use the language identifier from the column when saving an edited cell.

```java
String languageId = (String) col.extendedProperties().get("LanguageId");
String key = (String) row.get("ResKey");
ResourceTranslationService.save(store, languageId, key, (String) row.get(col.name()));
```

A null or blank value clears just that translation. An explicit save
can also supply English source text. If another connection inserts the
same pair first, the editor rolls back and attempts one update in a new
transaction. If the pair is missing, the original duplicate is reported.

`ResourceTranslationService.deleteResourceKey(store, key)` removes the key
from all languages, including inactive ones. Both operations mark the
current `SysStrResLocalizer` dirty on success. Other instances retain
their caches until explicitly invalidated.

## Declaring a module field

`FieldDef` describes a field used by a data module. Use `DataFieldDef` for
the physical database schema.

```java
var field = new FieldDef();
field.setName("CustomerName");
field.setMaxLength(100)
     .setGroup("Customer")
     .addFlags(FieldFlags.Required, FieldFlags.ReadOnlyUI);
field.checkDescriptor();
```

`ReadOnlyUI` controls editing in generated controls. Use `NoInsertUpdate`
to omit a physical column from generated writes and `Extra` for a field
that exists only in memory. An expression excludes a field from generated
SQL and cannot coexist with a default. The descriptor stores the expression
without evaluating it.

Declare defaults as text using a decimal point, ISO dates or local date-times
with seconds and up to seven fractional digits. Boolean defaults accept
`true` and `false` and produce integer values 1 and 0. A snapshot such as
`Product.Name` requires a writable physical field.

## Declaring a table with details and joins

`TableDef` groups the fields of a module table with its detail tables and
lookup joins. Use `addId()` for the configured primary key type or choose
a specific type when the database schema is fixed.

```java
var customer = new TableDef();
customer.setName("Customer");
customer.addIntegerId();
customer.addField("Name", DataFieldType.String, 96, EnumSet.of(FieldFlags.Required));
customer.addInteger("CountryId");
customer.addJoin("CountryId", "Country", "C").addString("Name");

var contact = customer.addDetail("Contact", "Id", "CustomerId");
contact.addIntegerId();
contact.addInteger("CustomerId");
contact.addString("Phone", 32);
customer.checkDescriptor();
```

The joined name is available through `customer.findColumnField("C__Name")`.
Multiple joins may reference the same physical table with distinct aliases.
Each join or detail needs its own descriptor instance. The add methods and
JSON loader establish parent links. Call `updateReferences()` after directly
editing the descriptor lists.

Call `createDescriptorTable()` to validate the definition and create a
single `MemTable`. A client that receives a server-validated definition can
call `createWorkingTable()` without registering the server's lookups and
locators locally. Both methods add local fields before projected columns
and apply defaults only to local fields. Integer keys start at -1 and
decrease for new rows. Attach detail tables and configure SQL separately.
Both methods bind local field expressions after all columns exist. A formula
can reference a field declared later or a projected column by its output
name, such as `C__Code` or an explicit alias like `CountryName`. Each table
has independent bindings. Invalid syntax, unknown columns and circular
dependencies prevent table creation.

## Registering a module definition

`ModuleDef` describes an item tree, its list queries, independent stock
queries and access requirements. Register the module once at startup.
The registry creates the top table and a `DEFAULT` list query using
`select * from` followed by the module name.

```java
var orders = DataRegistry.addModule("SalesOrder", "Sales orders");
orders.table().addStringId();
orders.table().addString("Name", 96);
orders.table().addString("RowVersion", 36);
orders.setRowVersionFieldName("RowVersion");
orders.setSecurityLevel(UserLevel.User);
orders.selectList().get("DEFAULT").addFilter("Name");
orders.updateReferences();
orders.checkDescriptor();
```

Call `updateReferences()` after editing the tree or query collections.
`getTables()` also restores the links and returns the top table followed
by its details in preorder, excluding joins. JSON loading and cloning
rebuild these links automatically. Registration permits incomplete
definitions. Call `checkDescriptor()` after declaring the fields and
registering any business code provider.

`canAccess(user)` requires every specified flag. Admin includes User,
User includes Guest, and God bypasses this check. ClientApp and Service
are independent. An empty set allows access even without a current user.
The host remains responsible for authentication.

`DataRegistry.addOrUpdateModule()` preserves omitted settings and changes
the first list query in place when SQL is supplied. Its filters survive.
For lookup tables, use `addLookupListModule()`, `addLookupListModuleWithCode()`
or `addLookupListModuleWithCodeAndIsActive()`. Their `addOrUpdate` variants
append missing fields and only rewrite the unchanged default query when
the table name changes. These operations configure descriptors in memory.

## Resolving the next startup step

The host supplies the connection, account and sign-in state. The core
can determine the next step without opening a connection or showing UI.

```java
StartupInfo info = StartupInfo.resolve(requiresConnectionSetup, hasUsers, signedIn);
if (info.step() == StartupStep.RequiresLogin) {
    info = info.withSupportedCultures(new String[]{"el-GR", "en-US"});
}
```

The first matching condition wins.

| Condition | Step |
|---|---|
| Connection setup required | `RequiresConnectionSetup` |
| `hasUsers` is null | `PreparingDatabase` |
| No accounts exist | `RequiresFirstRun` |
| Accounts exist and the client is signed out | `RequiresLogin` |
| Accounts exist and the client is signed in | `Ready` |

Both setup permissions default to false. The host decides whether to
offer first-account creation or database setup and whether to supply a
suggested database path. The `with...` methods return new records.
`supportedCultures()` returns a defensive copy or null if omitted.

Read a remote reply with `Json.deserialize(text, StartupInfo.class)`.
The JSON contract uses PascalCase property names and writes the step
as an enum name. An omitted `Step` defaults to `RequiresConnectionSetup`.
An explicit null step is invalid.

## Reading Boolean values from JSON

Use JSON `true` and `false` for Java `boolean` properties. A boxed
`Boolean` also accepts `null`. Both types reject numbers and quoted
values, including `0`, `1` and `"true"`. The same rules apply when
populating an existing object or reading array elements.

Integer-backed database flags keep their integer representation.
`Sys.toBoolean()` interprets null and zero as false and nonzero integers
as true.

## Reading enum values from JSON

An ordinary enum with a public instance method `int value()` accepts its
name, an integer code or a quoted decimal code. Each code must identify
one constant. For example, `DataMode.Edit` accepts `"Edit"`, `4` and `"4"`.
It still serializes as `"Edit"`. Enums without an explicit code use names.
JSON never uses declaration positions as numeric codes.

Descriptor properties that represent flags also accept a complete integer
mask. For example, `CommandDef.PlaceIn` accepts `"Menu, TreeView"`, `5` and
`"5"`. Unknown codes, unknown bits, fractions and overflowing integers are
rejected. For `ConfigPropertyDef.Scopes`, the mask bits are System (1),
Company (2) and User (4). Individual `ConfigScope` IDs remain 0, 1 and 2.

Enums marked with `@JsonEnumAsNumber`, including `DataRowState`, continue
to read and write JSON integers only.

## Declaring application commands

A `CommandDef` describes an action or a group of actions. A host can use
the same definition in several places. The following group appears in
both the menu and the navigation tree.

```java
var sales = new CommandDef();
sales.setName("Sales");
sales.setPlaceIn(EnumSet.of(CommandPlace.Menu, CommandPlace.TreeView));
sales.children().findOrAdd("Sales.Order.Open")
        .setForm("SalesOrder")
        .setSecurityLevel(UserLevel.User)
        .setSync(true);
sales.checkDescriptor();
```

`checkDescriptor()` validates the whole tree. `canExecute()` reports whether
the definition declares synchronous or asynchronous execution. Both modes
can be enabled. A group can leave both disabled. The host checks access
and availability when executing an action.

The default display mode is `TabPage`. Use `CommandDisplayMode.Dialog`
for a modal form. JSON stores placements as comma-separated names and
uses one name for the required security level. Omitted `SecurityLevel` and
`PlaceIn` default to `None`. An explicit null for either property is invalid.
When populating an existing command, both null checks run before any
updates are applied.

### Binding a command to a host

Use `Command.builder(definition)` to bind callbacks for one host. The
command retains the live definition and captures the handlers at build
time. For example, the host can supply an order selection and an editor.

```java
var openOrder = Command.builder(sales.children().get("Sales.Order.Open"))
        .canExecuteFunc((cmd, ctx) -> selectedOrder() != null)
        .executeFunc((cmd, ctx) -> openOrderForm(selectedOrder(), ctx))
        .build();
```

Each user has one `UserLevel`. Commands, modules, select views and
configuration properties each require one `SecurityLevel`. Use
`AppUser.builder().userLevel(UserLevel.Admin)` to assign a level.
`UserLevel.canAccess(user, required)` allows everyone for `None`.
Admin inherits User and Guest, User inherits Guest, and God has full
access. ClientApp and Service are independent. Inherited access does
not change the assigned level.

Use `canExecute(context)` to update the UI. Keep the condition quick and
free of side effects. Execution checks access again before calling the
condition. Denied access raises `SecurityException`. A false condition
skips the handler and yields null.

`execute(context)` requires a synchronous handler. `executeAsync(context)`
prefers a declared asynchronous handler and otherwise runs the synchronous
operation on the caller's thread. It returns a `CompletionStage<Object>`
that reports the result or failure.

### Registering commands for one host

Each host owns a `CommandRegistry`. Hosts can share definitions and bind
different handlers. Register a full command for actions that return results.
For simple actions, supply a `Runnable` or a function that accepts the
current context and returns a `CompletionStage<Void>`.

```java
var commands = new CommandRegistry();
commands.register(openOrder);
var refresh = commands.register("Sales.Refresh", "Refresh", "refresh.png",
        CommandPlace.ToolBar, () -> refreshOrders());
var menu = commands.createGroup("Sales", "Sales", CommandPlace.Menu,
        context, openOrder.definition(), refresh);
```

Registration checks the whole definition tree and requires the declared
execution modes to match the supplied handlers. Keep the name and modes
stable while registered. Names are unique ignoring case. `find()` returns
null for a missing command. `get()`, `execute()` and `executeAsync()` throw
`NoSuchElementException` immediately if the name is missing.

`createGroup()` returns an unregistered group in the supplied order. It
includes only commands registered and accessible to the current user.
Rebuild the group when the user changes. Use `canExecute()` separately
to update the enabled state. Removing a binding leaves an invocation
already inside its handler free to finish.

## Opening common icons

`TripousImages.open(fileName)` opens a fresh `InputStream` for a PNG in
the core JAR. Use the exact file name, including case and the `.png`
extension. Missing files and names containing path separators return
null. The caller closes the stream.

```java
try (var icon = TripousImages.open("accept.png")) {
    if (icon != null) {
        icon.transferTo(output);
    }
}
```

The [shared icons](tripous/src/main/resources/tripous/images/) are
available to desktop and web applications without a UI toolkit dependency.

For JavaFX, call `JavaFxAssets.register(Main.class)` at startup to include
resources relative to the application package. Each folder is searched in
registered packages first, then at resource roots. No JAR scanning is needed.
`findAsset(name)` checks the shared icons first, then `Images32`, `Images16`,
`Images`, `Assets`, `Binaries` and `Files`. Close the returned stream.

`findImage16(name)` prefers `Images16` over `Images32`, as does an explicit
16 × 16 request. `findImage32(name)` and `findImage(name)` keep the default
order. Each call returns a separate `ImageView` or null for a missing image.

## Broadcasting application events

Use `Broadcaster` to notify interested objects without keeping direct
references to them. Each listener receives all event names and decides
which ones to handle. Keep the listener reference for removal.

```java
IBroadcasterListener listener = args -> {
    if ("DataModule.Saved".equals(args.eventName())) {
        System.out.println(args.params().get("Id"));
    }
};
Broadcaster.add(listener);
try {
    Broadcaster.send("DataModule.Saved", this, Map.of("Id", 42));
} finally {
    Broadcaster.remove(listener);
}
```

For a subclass of `BroadcasterListener`, call `register()` explicitly after
construction. Both `unregister()` and `close()` remove the subscription.
The broadcaster holds strong references until removal. A listener can
override `isDisposed()` to skip delivery while still registered.

Each broadcast takes a snapshot of the listeners and skips the sender.
`send()` calls listeners in registration order on the caller's thread.
An exception stops delivery and reaches the caller. `post()` starts one
virtual thread per eligible listener and returns without waiting. Delivery
order is unspecified. Schedule UI work on the appropriate UI thread.

All recipients share one `BroadcasterArgs` and the supplied parameter map.
Prefer immutable parameters for posted messages. Removing a listener
does not cancel work already scheduled.

`Broadcaster.setActive(false)` disables new broadcasts.
`BroadcasterListener.setActive(false)` only disables local forwarding
through `onMessage(args)`. Subclasses decide when to call that method
from `processBroadcasterMessage(args)`. Local subscribers registered with
`addMessageListener()` receive the forwarding listener and the original
arguments.

## Local configuration dialog

Use `ConfigDialog.showModal(context, caller)` for a signed-in user or
`ConfigDialog.showApplicationSettings(caller)` for an application without
accounts. Register custom JavaFX nodes implementing `IConfigEditor` in
`TypeStore`. Their `saveValue()` must return the current representation
without side effects because the dialog also uses it to detect changes.

Switching scope prompts before discarding drafts. OK saves all editable
values of the current scope through `Config`, one transaction per property.
Database work and configuration callbacks run off the JavaFX thread.

## Exchanging configuration dialog settings

`ConfigDialogPacket.scopes()` groups editable settings by `ConfigScope`.
The ordered map preserves the application's display order through JSON
round trips. An empty array keeps an editable scope visible even if it
has no entries.

Each `ConfigDialogEntry` carries a `ConfigPropertyDef`, the displayed
string value and optional lookup choices keyed by their stored strings.
Use null for absent choices and an empty map for a lookup with no items.
The application callback `applyValueFunc` stays local.
Inside a packet, an omitted `TitleKey` displays the literal setting name.
An explicit key requests translation even when it equals `Name`.
Standalone descriptors retain their usual effective title key in JSON.

```java
var packet = new ConfigDialogPacket();
var entry = new ConfigDialogEntry(definition, "el", choices);
packet.scopes().put(ConfigScope.User, new ConfigDialogEntry[] {entry});
String text = Json.serialize(packet);

var changes = new ConfigDialogChanges(ConfigScope.User, Map.of(definition.name(), "en"));
String reply = Json.serialize(changes);
```

`ConfigDialogChanges` carries one scope and the submitted name/value pairs.
Use `ConfigDialog.showJsonModal(text, saveJson, caller)` to edit the packet.
The dialog prefers User and otherwise selects the first supplied scope.
OK sends only changes in that scope, including custom editor strings of
any length. It skips read-only objects and closes without calling
`saveJson` when nothing changed. An optional fourth callback opens the
Web API address editor with the dialog as its owner. Both callbacks run
on the JavaFX thread and return a completion stage. A failed save keeps
the draft available for retry.

The application selects visible settings and resolves defaults. On receipt
it checks the authenticated user's permissions and validates the submitted
values against registered definitions before calling `Config.setValue()`.

## Generating and validating passwords

`Passwords.generatePassword()` generates 12 characters with at least one
uppercase letter, lowercase letter, digit and character from
`Passwords.SPECIAL_CHARS`. The result satisfies `Passwords.isValid()`,
which requires all four categories and a length of 8 through 12.

The full generation overload takes the minimum length followed by switches
for uppercase, lowercase, digits and special characters. Generation uses
only enabled categories. At least one must be enabled. A short length is
raised to the number of enabled categories.

The validation overload follows the C# parameter order. After the password
and both length limits, pass lowercase first, then uppercase, digits and
special characters. A false switch removes a requirement and still permits
characters from that category. Validation rejects blank passwords.

These are optional application helpers. Account authentication and hashing
remain independent of these rules.

## Password interoperability

The core `tripous.Sec` class uses the C# Tripous.Seven account format.
`createSalt()` returns 16 random bytes in standard Base64. `deriveKey()`
uses PBKDF2-HMAC-SHA256 and returns 32 bytes. `hashPassword()` encodes
that key in Base64. Supply the same salt and iteration count to verify it.

```java
int iterations = 600_000;
String salt = Sec.createSalt();
String hash = Sec.hashPassword(password, salt, iterations);
boolean matches = Sec.verifyPassword(candidate, hash, salt, iterations);
```

Generate a fresh salt on each password assignment. Keep the password
text intact, including whitespace. The low-level methods leave account
validation to the caller. A mismatched password returns false. Malformed
Base64 or a nonpositive iteration count raises an exception.
`SecTest` includes fixed C# fixtures so the Java tests run without .NET.

## Encrypting text for exchange with C#

`Sec.encrypt()` and `Sec.decrypt()` use the Tripous.Seven AES-256-GCM
format. Generate a separate salt for encryption and keep it and the
iteration count with the encrypted message. Do not reuse the account
password hash as an encryption key.

```java
String salt = Sec.createSalt();
int iterations = 600_000;
String encoded = Sec.encrypt(message, password, salt, iterations);
String restored = Sec.decrypt(encoded, password, salt, iterations);
```

The Base64 payload contains a fresh 12-byte nonce, a 16-byte authentication
tag and the encrypted UTF-8 bytes, in that order. Empty text is valid.
Malformed Base64 and incomplete headers raise `IllegalArgumentException`.
Authentication failure raises `SecurityException` without returning plaintext.

## Application accounts

Create an `AppUserAccounts` with the connection that owns the installed
system schema. The service captures `DbConfig.sysAppUserTableName()` and
the command timeout at construction. Each operation owns its transaction.
Account commands bypass SQL statement and parameter logging in `SqlStore`.

```java
var accounts = new AppUserAccounts(Db.getConnectionInfo("Main"));
var user = accounts.authenticate(userName, password, selectedCulture);
if (user != null) {
    var context = new UserContext(user);
    accounts.changePassword(context, password, newPassword);
}
```

During initial setup, `hasUsers()` counts inactive accounts as well.
`createFirstAdministrator(userName, fullName, password)` checks the empty
table inside its transaction and creates the initial God account with the
shared bootstrap ID and culture `en-US`. For later accounts, call
`createUser(context, userName, fullName, password)` with an active
administrator or God context. The new user starts at the User level
and inherits the caller's session culture, defaulting to `en-US` when null.

Authentication returns null for missing or inactive accounts and incorrect
credentials. The login UPDATE writes only `LastLoginAt`. It requires an
active account and the same `UserLevelId`, password hash and salt read
earlier in the transaction. A zero row count rejects the login before
the session callback runs. A new login reads the current level. Text
comparisons use the database column collation. Provider errors, including
transaction conflicts, propagate to the caller.

A blank or omitted login culture selects the stored preference. A supplied
language applies to this session only. `findActiveProfile(id)` reads the
current profile without updating login time. Pass the session language to
`findActiveProfile(id, sessionCultureCode)` to retain it while refreshing
permissions. Null selects the stored language and an empty string preserves
a session without a language. An unavailable or inactive account returns null.

`changePassword` checks the current password and guards its update with
the old hash, salt and active status. `resetPassword(context, userId, newPassword)`
rechecks administrator permissions in the database and permits an inactive
target. Only God can reset a God account. Both operations accept an optional
`IPasswordChangeAction` that receives the active transaction and target ID.
Use it for related database writes. Let the service commit. Throwing from
the callback rolls back the password update and related writes together.

Every successful assignment writes a fresh salt, the hash and UTC
`PasswordChangedAt` together. Authentication leaves this timestamp alone,
including legacy null values. Edit permanent preferences through
`SysAppUserDataModule`.

## Registering system modules

Call the required registration methods once at startup. Each returns a
`ModuleDef` and adds it to `DataRegistry.modules()`. Omit the connection
name to use the current default. Registration uses the field definitions
from `SystemSchemaVersion1` and performs no database installation or upgrade.

```java
SystemDefs.registerCompanyModule("Main");
SystemDefs.registerConfigModule("Main");
SystemDefs.registerLanguagesModule("Main");
SystemDefs.registerNumberSeriesModule("Main");
SystemDefs.registerAppUsersModule("Main");

try (var module = DataRegistry.createModule("SysLang", adminContext)) {
    module.listSelect(module.moduleDef().selectList().get("Default"));
}
```

All five definitions require administrator access and use a single list
named `Default`. Their string keys have length 40 regardless of the
application's primary key convention. Duplicate registration fails.

| Module | List and editor behavior |
| --- | --- |
| `SysCompany` | Lists companies by code. |
| `SysConfig` | Orders by scope, owner and name. The item includes `TextValue` while the list omits it. |
| `SysLang` | Marks the code as read-only during editing. Editors may set it during insertion. |
| `SysNumberSeries` | Stores `ResetPeriodId` and exposes the period name as `ResetPeriod` for display and filtering. |
| `SysAppUsers` | Edits existing profiles. The list displays and filters by the user level name. |

`SysConfig` uses the ordinary writable `DataModule`. A configuration
inspection form must provide its own read-only behavior.
Number series registration preserves an existing `ResetPeriod` lookup.
Otherwise it creates an enum lookup using the same numeric values as the
list projection. The query trims the CASE result so that fixed-width
padding on Firebird does not change the names sent to clients.

### Editing application users

`SysAppUserDataModule` excludes `Password` and `Salt` even when schema
completion is enabled. Account creation, deletion and list saves are
unavailable. The editor can update `FullName`, `UserLevelId`, `CultureCode`,
`Email`, `Phone`, `IsActive` and `Remarks`. The language lookup offers a
null choice and active languages with a nonblank culture name.

Local changes to `UserName`, `LastLoginAt` or `PasswordChangedAt` fail
validation. JSON updates require a complete item structure with one
modified row and no deletions. The server reloads the account and copies
only the seven editable values. Concurrent profile edits use last writer
wins. The generated UPDATE leaves account timestamps untouched.

Only active administrators or God users can change activation. They
cannot deactivate themselves or assign God privileges. Only a God user
can edit a God account, which must stay active and retain its level.

The stored identifiers are None (0), Guest (1), User (2), Admin (4),
ClientApp (8), Service (256) and God (4096). The profile lookup and
list use these seven names. The text filter defaults to `Contains`
and also supports `Equal`. The list labels unsupported values as
`Invalid`.

Authentication, profile saves and administrative checks reject unknown
or combined identifiers. Before upgrading, review existing accounts
and choose one valid level for each legacy combination. No automatic
conversion is performed. For the default table, identify affected rows
with this read-only query.

```sql
select Id, UserLevelId from SYS_APP_USER
where UserLevelId is null or UserLevelId not in (0, 1, 2, 4, 8, 256, 4096)
```

Descriptor JSON accepts one level name or its numeric identifier.
The `JsonDataModule.SecurityLevel` array remains empty for unrestricted
access and otherwise contains one name. Multiple entries are invalid.

## Reading and appending system log entries

Use `SystemDefs.registerSysLogModule("Main")` to register the administrative
`SysLog` reader. Its list orders entries by descending UTC timestamp and
then by ID. Load the item to read the full `LogMessage`. The module rejects
ordinary insertion, deletion, commits and list saves.

`SystemDefs.createSysLogModule("Main")` creates an independent definition
without changing the registry. Both definitions require administrator
access by default. A trusted writer can use a separate module instance.

```java
var definition = SystemDefs.createSysLogModule("Main");
try (var log = (SysLogDataModule) definition.create(adminContext)) {
    log.append(row -> {
        row.set("Id", UUID.randomUUID().toString());
        row.set("LogTime", "2026-12-22 13:14:15.123");
        row.set("LogYear", 2026);
        row.set("LogMonth", 12);
        row.set("LogDayOfMonth", 22);
        row.set("LogLevel", "Info");
        row.set("LogMessage", "Import completed");
    });
}
```

The callback fills a detached row before the transaction begins. The module
truncates bounded strings without splitting a UTF-16 surrogate pair and
leaves the current item unchanged. It executes the generated INSERT through
the provider in its own transaction so that SQL statement and error logging
in `SqlStore` cannot enqueue another entry for this command.

Use `LogTime` with `Between` for inclusive ranges in the fixed-width UTC
format shown above. Other filters are `Level`, `LogUser`, `Source`, `Host`,
`Scope`, `Year`, `Month` and `DayOfMonth`.

## Initializing a local data module

Register the connection named by the definition in `Db.connections()`.
Call `definition.create(context)` or use the registered module name.
Both factories check access before constructing the configured class.
Register application subclasses with `TypeStore.register(MyModule.class)`
and supply a public no-argument constructor.

```java
try (var module = DataRegistry.createModule("SalesOrder", context)) {
    MemTable tblOrder = module.itemTable();
    MemTable tblList = module.listTable();
    // Both tables start empty. The item tree already has its generated SQL.
}
```

Each instance owns its item tables, list and stocks. `getTable(name)`
searches the item tree alone. The root starts with active details.
Stocks load immediately from their SELECT or, when omitted, from the
validated stock table name. A missing list definition gets a single
`DEFAULT` SELECT. Initialization leaves the editing mode at `DataMode.None`.

Override `loadDefaultValues()` to read reusable defaults after the store
and working tables are available. The detail hook `setDefaultValues(tbl, row)`
runs for new detail rows before `newRowAdding`. An SQL failure in a synchronous
table listener retains its cause in a `TripousRuntimeException`.

Direct initialization accepts a definition with an optional user context.
After a failed initialization the same instance can be initialized again.
After success, another initialization is rejected. Closing a module releases
its own tables and subscriptions permanently. The registered description,
connection and caller's context remain available.

## Working with a form data source

`IDataModule` supplies the working tables and operations a form needs from
a local or remote source. Use `listTable()` for the grid and `itemTable()`
for the editable root. The default `getTable(name)` searches the root and
all nested details, ignoring case. The separate list table is outside this tree.

`TableList` holds named memory tables in order. It rejects blank names,
duplicate instances and duplicate names ignoring case. Use `find(name)`
for an optional table and `get(name)` for a required one.

`DataMode` describes the editing session. Its stable values are `None` (0),
`Insert` (2) and `Edit` (4). Use `hasChanges()` to detect pending edits,
including edits confined to details.

The six asynchronous methods of `IDataModule` return JDK `CompletionStage`
results. The local `DataModule` executes each operation on the calling
thread and returns an already completed stage. Database calls can block
that thread. Compose dependent operations using the returned stages.

```java
CompletionStage<Object> save(IDataModule module) {
    return module.commitAsync().thenApply(ignored -> module.lastCommittedId());
}
```

The local `commitAsync()` calls `commit(false)`. Use `lastCommittedId()`
to obtain the saved key. If `edit(rowId)` returns false, `editAsync(rowId)`
completes normally. Inspect the local module's `lastTableSetResult()` for
`InvalidId` or `NotFound`. Exceptions from local operations complete their
stages exceptionally. Filter discovery through `getListFilterDefinitions(select)`
is synchronous and can throw `SQLException` when reading database metadata.

Both `addDetailAsync(tbl)` and `jsonGetRowDefaults()` call
`canAddDetailLine(tbl)` before creating a detail row. The default check
requires a current, non-deleted row in the immediate master. For JSON
requests the module selects the requested parent and its ancestors first.
Override this method to control when a user can add a line. Enforce
mandatory business rules in `checkCanCommit(reselect)` as well, since
clients can submit rows without requesting defaults.

## Loading and editing a DataModule list

Use `module.listSelect(select)` to load a declared SELECT. Supply a separate
collection of active filters to bind application values. For example, given
a SELECT that projects a string column named Customer, use

```java
var select = module.moduleDef().selectList().get("ByCustomer");
var filters = new SqlFilterDefs();
filters.add("Customer").setConditionOp(ConditionOp.Contains).setValue("Smith");
int count = module.listSelect(select, filters);
```

`module.getListFilterDefinitions(select)` validates Boolean filters and
returns the shared declarations when present. Keep input values separate
from those declarations. For an empty definition the method returns fresh
suggestions from the result metadata. Passing null or empty active filters
executes the original query.

The SQL overloads accept SQL text and optional `SqlParams`. Blank SQL
returns zero and leaves the current rows in place. Omit the outer row limit
from list SQL. The module applies `Db.settings().defaultRowLimit()` after
filtering and ordering. The existing `listTable()` receives the rows.

Configure the key and the required write statements on the list table
before calling `listSave()`. Use `listCancel()` to discard pending list
edits. Both operations preserve item edits. Selection and saving clear
`lastTableSetResult()` before execution and publish the table set result
before propagating its exception. An `AfterCommitFailed` result means the
database already committed the changes. Cancellation preserves the result.

## Selecting a list with JSON filters

Declare each client filter on the registered SELECT. For example, a query
named `ByCustomer` that projects a column named `Customer` can expose the
filter `select.addFilter("Search", "Customer")`. On an initialized module,
request the list with the filter name and its operand.

```java
var search = new JsonSelectFilter();
search.setName("Search");
search.setConditionOp("Contains");
search.setValue("Smith");
var filters = new JsonSelectFilters();
filters.add(search);

var result = module.jsonSelectList("ByCustomer", filters);
String selectedName = result.selectedName();
JsonDataTable packet = result.table();
```

A blank SELECT name picks the first declaration. The result retains the
registered name, display labels and column types. A filter may specify a
matching SELECT name. Only declared filters are accepted. The server supplies
the SQL field name and logical type. Boolean equality selects a fixed SQL
predicate. Other comparisons bind their operands as parameters.

An omitted connector means `And`. Repeated names and `Or` are supported.
An omitted comparison uses the declaration's condition. Boolean fields
accept equality. String fields accept equality, contains, starts with and
ends with. A string filter also accepts `Between` when its server definition
declares that condition or the module permits it, as in `SysLogDataModule`.
Numeric and date fields accept equality, inclusive lower and upper
bounds and `Between`. A null operand or incomplete range omits the predicate.
The list row limit applies after filtering and ordering.

Override `buildListSelectSql()` to supply a custom `FilteredSql` with its
bindings. An unchanged statement with no bindings goes through
`listSelect(SelectDef)`. Other statements use `listSelect(String, SqlParams)`.

## Editing an item with DataModule

`insert()` prepares a new root row in memory. Override `setDefaultValues()`
for this row and `setDefaultValues(MemTable, DataRow)` for new detail rows.
The main row receives its defaults and audit values in mode `None`. The
`inserted()` hook runs in mode `Insert`. If preparation fails, the module
clears the tree and preserves any cleanup failure as a suppressed exception.

The default `setAuditValues()` uses one UTC timestamp for the declared
`CreatedAt` and `ModifiedAt` columns. Creation fields apply to added rows
only. Declaring either `CreatedBy` or `ModifiedBy` requires a current user
ID even when updating a row with only a creation user field.

`edit(rowId)` loads the requested tree and enters mode `Edit` on success.
An invalid or missing key returns false and leaves the module in mode
`None`. Loading errors propagate to the caller. `lastEditedId()` retains
the last successfully loaded key.

`hasChanges()` includes every detail level. By default, pending item
changes block insert, edit and delete. The overridable `checkCanInsert()`,
`checkCanEdit(rowId)` and `checkCanDelete(rowId)` run before the corresponding
operation flag becomes active. The flags track nested calls independently
of the session mode.

`cancel()` discards pending item changes in memory. It removes a new item
and returns to `None`, keeps an existing item in `Edit` with its current
detail selection, and does nothing in `None`. List edits remain independent.

`delete(rowId)` reloads the target and deletes it through `TableSet`.
Inspect `lastTableSetResult()` for an invalid or missing key. Both success
and `AfterCommitFailed` update `lastDeletedId()`. Only success calls
`deleted(rowId)`. Loading and deleting share one transaction. This
overload does not compare the version previously seen by the caller.

Use `delete(rowId, expectedRowVersion)` to check the version the user saw.
A stale version raises `RowVersionConflictException` and leaves the tree
intact. The same overloads are available on `deleteAsync` and `jsonDelete`.
An explicitly supplied version must be a valid 36-character UUID, even
when version checking is optional. An `IDataModule` implementation without
version support returns a failed stage for the two-argument call.

`ModuleDef.setRequireRowVersionOnDelete(true)` requires a configured
`rowVersionFieldName` and rejects deletion by ID alone before application
hooks run. The default is false. The server enforces the module definition
and publishes `RowVersionFieldName` and `RequireRowVersionOnDelete` in
`JsonDataModule`. When the version is required, include its field in the
handwritten list SELECT. Capture the version from the selected row before
confirmation and pass it with the delete request. Fetching a new version
would miss changes since the list was loaded.

## Capturing a DataModule as JSON

Create a packet from an initialized module to capture the list, item tables,
stock tables and current editing mode. This reads the in-memory session,
including pending edits, without issuing queries or accepting changes.

```java
var packet = new JsonDataModule(module);
String json = Json.serialize(packet);
var copy = Json.deserialize(json, JsonDataModule.class);
```

Each `JsonDataTable` contains ordered columns, relationship metadata and
locator plans. In each `JsonDataRow`, the position in `Data` matches the
position in `Columns`. The `Rows` array includes unchanged, added and modified
rows. The `Deleted` array carries original values in table order. Deserializing
the packet creates transfer objects. It leaves the editing session untouched.

For a standalone SELECT, use `new JsonDataTable(tbl, null, select)` to
apply display labels and column types. A SQLite expression with no observed
values may need a single explicit presentation type, such as
`select.setColumnType("Total", DataColumnType.Decimal)`. Once SQLite supplies
a concrete type, the packet uses it for storage and retains the presentation
override.

Int64 keys are JSON numbers. JavaScript clients that require exact keys
outside the safe integer range must preserve the numeric tokens before
conversion to JavaScript Number values.

## JSON item operations

Use the JSON methods on an initialized module to return packets from the
normal editing workflow. The methods return Java objects that callers can
serialize with `Json.serialize()`.

```java
try (var module = definition.create()) {
    JsonDataModule initial = module.jsonInitialize();
    JsonDataModule loaded = module.jsonEdit("5000000000");
    List<JsonItemFactBox> boxes = module.jsonGetFactBoxes(null);
}
```

- `jsonInitialize()` captures the current session without reloading it.
- `jsonInsert()` prepares an unsaved item, including the usual defaults.
- `jsonEdit(id)` loads the item tree. A missing item raises
  `NoSuchElementException`.
- `jsonGetFactBoxes(id)` loads the requested item first. A null or blank ID
  uses the current context, including pending edits.
- `jsonDelete(id)` and `jsonDelete(id, expectedRowVersion)` follow the module
  deletion policy. Repeating a successful request leaves a `NotFound`
  status in `lastTableSetResult()`.

Edit and delete require a nonblank ID. The protected `jsonConvertRowId(id)`
hook parses integer keys at the declared width and preserves string keys
exactly. Applications can override it for custom ID formats.

## Requesting defaults and saving an item tree

Create a fresh module for each request. Both operations validate the module
name and require every item table exactly once, including empty details.
Table order is immaterial. List every column in server schema order because
row values are positional. Names are compared case-insensitively. A client
can send just the column names, for example
`"Columns": [{"Name":"Id"},{"Name":"Caption"}]`. The server supplies
the types, constraints and expressions.

`jsonGetRowDefaults(tableName, parentId, packet)` returns a table containing
one new row without saving it. For the top row, supply an empty tree and
no parent. For a detail, send the current Insert or Edit tree and the
immediate parent's key as text. The module selects the parent's ancestors
before applying detail defaults. Append the returned row to the client tree.

```java
try (var module = definition.create()) {
    JsonDataModule saved = module.jsonCommit(packet);
}
```

`jsonCommit` restores rows using the same server schema, applies deferred
deletions deepest first and calls `commit(true)`. Replace the client tree
with the returned packet to pick up assigned keys and the new row version.
If reconstruction fails, discard the request module. Earlier tables may
already contain rows in memory.

## Remote operation contracts

The Maven artifact `tripous:tripous-remoteops` exports the package
`tripous.remoteops`. The client assigns a GUID to the request. The operation
receives the record identifier separately in `Params.Id`.

```java
var request = new RemoteRequest();
request.setId(UUID.randomUUID().toString());
request.setOperationName("DataModule.Edit");
request.setClientType(RemoteClientType.Desktop);
request.setParam("ModuleName", "Customer");
request.setParam("Id", "CUSTOMER-001");
String requestJson = Json.serialize(request);
```

Use `toJsonObject()` to include named results alongside `IsSuccess` and
`ErrorText`. It returns an independent map and preserves explicit null results.
Use `containsKey` to distinguish a null result from an absent one.

```java
var response = new RemoteResponse();
response.setResult("DataModule", packet);
String responseJson = Json.serialize(response.toJsonObject());
```

### Registering and executing operations

Call `RemOp.initialize()` at host startup. It registers the built-in operations
as one batch. A name conflict leaves the registry unchanged. Repeating a
successful initialization is safe.

```java
RemOp.initialize();
var ping = new RemoteRequest();
ping.setId(UUID.randomUUID().toString());
ping.setOperationName("Ping");
RemoteResponse reply = RemoteOperations.execute(ping);
```

For application operations, extend `RemoteOperation` with a public no-argument
constructor and implement `execute(RemoteRequest)`. Declare a name with
`@RemoteOperationName("Sales.Summary")` and call
`RemoteOperations.register(SalesSummary.class)`, or register an explicit name
with `RemoteOperations.register("Sales.Summary", SalesSummary.class)`.
Names are case-insensitive. Named modules must export the handler package
to `tripous.remoteops`.

The host passes its trusted `UserContext` to `RemoteOperations.execute(request, context)`.
Each call validates the request GUID and runs a new instance synchronously.
Reusing a GUID executes the operation again. Check `reply.isSuccess()` and
handle technical errors in the host before exposing messages to clients.

### Remote DataModule operations

Each operation requires `ModuleName`. The dispatcher supplies the host context
to a fresh module created through `DataRegistry`. The module is closed after
the operation captures its results. Pass the current item tree in `DataModule`
or its alias `Packet` when the operation needs a working copy.

| Operation | Additional parameters | Named results on success |
|---|---|---|
| `DataModule.Initialize` | None | `DataModule` |
| `DataModule.Insert` | None | `DataModule` |
| `DataModule.Edit` | `Id` | `DataModule` |
| `DataModule.GetRowDefaults` | `DataModule`, `TableName`, `ParentId` for details | `Table` |
| `DataModule.GetFactBoxes` | `KeyValue` with fallback to `Id` | `FactBoxes`, `FactBoxCount` |
| `DataModule.SelectList` | Optional `SelectName` and `Filters` | `Table`, `SelectName` |
| `DataModule.Commit` | `DataModule` | `DataModule`, `Id` when available |
| `DataModule.Delete` | `Id`, `ExpectedRowVersion` when required or requested | `Success` |

Module handlers include `TableSetResultStatus`, which is null when no table set
outcome is available. If closing the module fails, `Sys.logError` reports
the cleanup error and the completed response stays intact.
A failed operation can still return a saved `Id` with
`Success` or `AfterCommitFailed` as its table set status. Verify the outcome
before retrying a save.

For versioned deletes send the version read with the selected row. Explicit
null, blank and malformed versions are rejected. A stale version fails with
`RowVersionConflict`. Deleting an already absent item succeeds with `NotFound`.

### Remote lookups and locators

Supply `ModuleName` and `ReferenceField` for all three operations. Omit
`TableName` for the main table or specify a table in the module's item tree.
The server checks module access using the host's user context, then resolves
the field by name before trying its alias. The field determines which
registered lookup or locator the request can use.

| Operation | Named results |
|---|---|
| `Lookup.GetList` | `Table` with `Id` and `Name` columns |
| `Locator.GetInfo` | `Locator` and the field's `MapPlan` |
| `Locator.Execute` | `Status`, `Message`, `Count`, `WebForm`, `Table` and `MapPlan` |

For `Locator.Execute`, pass `KeyValue` to resolve a key or use `SearchTerm`,
`SearchField` and `IsMultiRow` to search. The server builds the locator context
using the module's connection. Clients that cannot represent a 64-bit integer
exactly can send its decimal digits as a string.
For row-bound searches, use `LocatorExecute.setSearchParams(request, search)`.
It copies the search criteria and declared scalar values into the request.
The server checks the `Parameters` object against its registered definition.
Never send the local context or the work row.

Check `IsSuccess` before reading the locator's `Status`. A successful call can
return `TooManyResults` with a null `Table`. Ask the user to narrow the search.

## Restoring rows from a JSON packet

Prepare the destination schema first. The destination column order and types
determine how the packet values are read. Each row needs a slot for every
column, including calculated columns whose values are recomputed locally.

```java
var packet = Json.deserialize(json, JsonDataTable.class);
packet.rowsTo(tblTarget);
```

`rowsTo` appends to existing rows. It checks row states, value counts and
type conversions for both `Rows` and `Deleted` before inserting anything.
A constraint or event handler can still fail during insertion. Earlier
insertions remain in the table. For a `MemTable`, the method opens and closes
a data load only when the caller has no load in progress.

The packet contains one set of values per row. A restored modified row keeps
its `Modified` state and uses the incoming values as its baseline. Rejecting
changes cannot recover edits made before the packet was created. Deleted
rows retain their original values in `deletedRows()`.

Integer columns accept exact numeric values and numeric strings. Binary
columns accept Base64. Dates and local timestamps use ISO text. A Java
`LocalDate` can read a .NET midnight timestamp. The C# packet in
`Tests/tripous-tests/src/test/resources/csharp/item-rows.json` exercises
all four transferable states and a key outside the JavaScript safe integer range.

## Reading item FactBoxes

Declare FactBoxes before creating the module. Register custom subclasses of
`ItemFactBoxProvider` with `TypeStore`. The two built-in providers are
registered automatically.

```java
definition.factBoxes().findOrAdd("Info")
        .setProviderClassName(ItemInfoFactBoxProvider.class.getName());
definition.factBoxes().findOrAdd("Structure")
        .setProviderClassName(DataModuleStructureFactBoxProvider.class.getName());

try (var module = definition.create()) {
    if (module.edit(rowId)) {
        List<JsonItemFactBox> boxes = module.getFactBoxes();
    }
}
```

Each request creates a fresh provider for each visible declaration in order.
Providers see the current row, including pending edits, or a null row if no
item is selected. The module does not reload the item. Each result contains
the name, resolved title and provider data. Desktop control and web view
names remain on the declaration. Descriptor validation includes hidden boxes.

The item summary preserves the key type. The structure provider describes
all detail levels, including hidden tables, and reports separate visibility
counts. Joins contribute to the join count of their owning table.

Desktop renderers extend `ItemFactBoxControl`. Use `bindFactBox(context, data)`
for local values and `bindRemoteFactBox(context, packet.data())` for decoded
packets. `ItemInfoFactBoxControl` accepts a summary map or an
`ItemStandardInfoFactBoxData` with an optional structure.
`ItemStructureFactBoxControl` displays the table tree on its own.
`getClipboardText()` returns aligned plain text including collapsed sections
and leaves the system clipboard untouched.

After binding, use \`ItemPage.toggleFactBoxPane()\` to show or hide the
inspector. Info includes the module structure. Data lets Admin and God
inspect and sort work rows without moving the editor. Visible module
FactBoxes precede form FactBoxes and win duplicate names. Register each
custom renderer with \`TypeStore\` and set \`desktopControlClassName\` on its
definition. Call \`getFactBoxText()\` to collect the current sections even
when the pane is hidden.

A remote item source implements `IFactBoxDataSource.loadFactBoxesAsync(rowId)`
to return the saved item's packets in one request. The page keeps Info local,
matches custom sections by name and loads only while visible. A hidden pane
retains results for the same row and clears them when the row changes.
Renderers should clear their content on `bindFactBox(context, null)`.

## Saving an item with DataModule

Call `commit(false)` to save the tree and return its primary key. Use
`commit(true)` to reload the saved tree, for example to read values assigned
by triggers. Neither operation refreshes the list. A successful save puts
the module in `DataMode.Edit` and publishes `lastCommittedId()`.

The module clears `lastTableSetResult()`, calls `endEdit()`, applies audit
values and calls `checkCanCommit(reselect)`. Local data rows apply changes
immediately. Override `endEdit()` if an application needs to finish other
edits before validation. Audit assignments remain in memory if validation
fails. Call `super.checkCanCommit(reselect)` in overrides to retain the
default validation.

`FieldFlags.Required` is a business rule independent of storage nullability.
The default check examines added and modified rows throughout the item tree,
including details hidden by filters. A required field rejects null, empty
strings and whitespace-only strings. Zero and false are valid values.
Unchanged and deleted rows are skipped. The rule applies to single, batch
and JSON item commits. It also applies when no editor is bound.

New rows can defer generated integer keys, the main row version and an
automatically numbered main code until posting. If numbering is skipped,
a required code must still be supplied before the insert.

Throw `TripousBusinessException` from `checkCanCommit(reselect)` when a
business rule prevents saving. Give the user a message such as
"Enter a document date before saving." Keep technical details in the cause
or the inherited `data()` map. The module propagates the same exception
instance. If a transaction hook throws it after posting and before commit,
the transaction rolls back and the user can correct the pending edits.

`isCommitting()` becomes true after validation and remains true through
`committed(reselect, rowId)`. The `committing(reselect)` hook runs before
the transaction starts. To post related SQL atomically, override
`tableSetTransactionStageCommit(args)` and pass the active transaction
to the store, for example at `Post` with `ExecTime.After`.

Inspect `lastTableSetResult()` if saving throws.

- A failure before invoking the table set leaves the result null.
- `CommitFailed` and `RowVersionConflict` preserve the mode and previous
  committed key. After confirmed rollback, generated keys and versions
  revert while application edits remain available for correction.
- `AfterCommitFailed` records the confirmed key and sets the mode to
  `None`. A failed reload is one example. Check the stored item before
  deciding what to do next.
- If the final `committed` hook throws, the table set result remains
  `Success` and the module remains in edit mode. The database already
  committed the item.

## Identifier limits

`DbConfig.generatedIdentifierMaxLength()` controls the length of generated
ASCII identifiers and defaults to 63. The following settings record target
limits independently. Changing them does not affect name generation or
alter the database.

| DbConfig property | Default |
|---|---:|
| `postgreSqlIdentifierMaxBytes()` | 63 bytes |
| `mySqlIdentifierMaxCharacters()` | 64 characters |
| `oracleIdentifierMaxBytes()` | 128 bytes |
| `firebirdIdentifierMaxCharacters()` | 63 characters |
| `msSqlIdentifierMaxCharacters()` | 128 characters |

## Completing table definitions from database metadata

`DbConfig.allowUpdatingTableSchema()` defaults to `false`. When enabled,
`DataModule.initialize()` clones the definition, reads a fresh schema and
completes the private copy before validation. An inferred Int64 relation
field linked to an Integer field becomes Integer. This propagates through
the tree while explicit types stay unchanged. The setting does not alter
database tables or affect SELECT result metadata.

The internal `TableDef` completion routine preserves declared field types
and appends missing fields in database column order. It refreshes nullability
and known string lengths for native fields. Newly inferred fields can enter
generated writes. Identity and computed columns receive `NoInsertUpdate`.
If type inference fails, earlier changes to the definition remain in place.

## Preparing an item in memory

`TableSet` coordinates a list and a separate item tree supplied by the caller.
`listCancel()` rejects changes to the list alone. `hasChanges()`,
`acceptChanges()` and `rejectChanges()` cover the item and all its details.
These operations do not access the database.

`listSelect(sqlText)` and `listSelect(sqlText, params)` replace list rows
without changing the item tree. Null or blank SQL uses the list table's
`sqls().selectSql()`. Check the returned `TableSetResult` for `Success`
and the row count, `ListSelectSqlEmpty` for missing SQL, or
`ListSelectFailed` and the exception for a failed load.

`listSave()` posts list deletions, updates and inserts in that order in
one transaction. It uses original values for deletes and current values
for updates and inserts. Supply row statements in `sqls()` or enable
`TableSetFlags.GenerateSql` to fill missing statements from database
metadata. The list needs a single String, Integer or Long key when
there are changes. Existing keys cannot be edited.

The list accepts changes after commit. Details and the item tree are
outside this operation. After a successful rollback, temporary integer
keys are restored in reverse order and edits remain pending.
`ListSaveFailed` means the commit was not confirmed. Check database
state if the transaction outcome is uncertain. `AfterCommitFailed`
means the write committed. Reload the list before further edits in
that case to avoid posting the same changes again.

`load(rowId)` clears the current item and all its details, including pending
edits, before checking the identifier. The list is independent. A null or
blank identifier returns `InvalidId`. A missing row returns `NotFound`.
On `LoadFailed`, the method attempts to clear the entire item tree again.

The item uses `selectRowSql()` with the key field as its parameter name.
Each detail uses `selectSql()` and a single registered master-detail column
pair. Keep the table name available for the qualified detail restriction.
The loader uses one transaction and batches up to 100 distinct non-null
parent values per query. It combines the restriction with an existing
WHERE using `SelectSql.setWhereUser()`. Detail queries must return their
key and relation fields. Duplicate keys are imported once per detail table.
Successful loads leave rows unchanged and synchronize the work views.

### Deleting an item tree

`TableSet.delete(rowId)` discards pending item edits and deletes the
current stored item. The provider's locking read of the root, the load
of the entire tree and the deletes share a single transaction. SQLite
uses its configured transaction mode and a plain SELECT. Concurrent
detail writers must coordinate through the same root.

`TableSet.delete(rowId, expectedRowVersion)` also compares the stored
version with the exact string seen by the caller, including letter case.
Pass the version from the row the user reviewed. The overload requires
a configured version field and a standard 36-character UUID. Invalid
arguments for the version check throw before the previous tree is cleared.
Writers must advance the root version for detail changes as well.

Both Start notifications precede loading. The context is null at
Start/Before. SQL executed by a Start/After listener participates in
the delete transaction. A missing root or a root excluded by the item
SELECT returns `NotFound`. A stale version returns `RowVersionConflict`.
Both paths roll back without Post or Commit notifications.

At Post/Before the loaded rows are already marked for deletion. Each
affected table needs a `deleteRowSql()` statement. Deletes use original
values. Updates and inserts proceed from masters to details in declaration
order within each level. Declare referenced tables before dependent tables
at the same level. For example, Mini CRM declares Contact before Activity
because Activity can reference Contact.

By default, `delete()`, `commit()` and `commitBatch()` post deletes in the
reverse of the insert order, deepest level first and Activity before Contact
in this example. `TableSetFlags.NoCascadeDeletes` preserves the forward order,
starting with the master so foreign key constraints can reject the deletion.

A locking or load failure returns `LoadFailed` and clears partial data.
On a posting failure the method attempts to roll back and restore the
loaded tree. `AfterCommitFailed` means the deletion committed despite
a later failure. The tree is not restored in that case.

### Saving an item tree

`commit(reselect)` saves one active item and its detail tree in a single
transaction. It posts deletes first, followed by updates and inserts from
master to detail. Generated integer keys replace temporary values in the
matching child rows. A confirmed rollback restores these keys, references
and version values while retaining user edits for a retry.

### Detail ownership during item saves

`commit()` and `commitBatch()` use the same checks for local edits and
restored JSON rows. Each detail needs a unique, non-null key and exactly
one parent in the item tree. A new row may refer to a temporary parent
key. An existing row cannot belong to a newly added parent. Deleted rows
participate using their original keys and links.

Before posting, the transaction verifies the stored links of modified
and deleted details and the existing ancestors of every changed detail.
For example, adding a note to an unchanged address requires verifying
that the stored address belongs to the current customer. The check reads
from the root down in batches of up to 100 keys using the provider's
locking query. SQLite retains its configured transaction mode.

A missing row or mismatched link fails the save and rolls back the
current transaction group. A single save reports `CommitFailed`.
Moving an existing detail between parents requires a dedicated business
operation. The application remains responsible for authorizing access to
the top item.

### Item versions and completion

An optional string version field on the item enables optimistic concurrency.
Use the standard 36-character UUID format. Every commit of an existing
item checks and advances its version, including detail-only changes and
saves without edits. A stale or deleted item returns `RowVersionConflict`.

On success the result contains the item key. With `commit(true)`, the
item is reloaded after commit to pick up server changes. A failed reload
can leave the tree empty. `AfterCommitFailed` retains the committed key
so the caller can reload without repeating the write.

`processEmpty()` discards all item rows and pending deletions while retaining
the schema, relations and SQL. `processInsert()` clears the tree and adds
one new top-level row with defaults, its key and calculated values.

By default, `MemTable` assigns an uppercase GUID to a new row with a blank
single string key of unlimited length or a maximum length of at least 40.
The generator `MemTable.genId()` returns a 36-character UUID.
Use `MemTable.genId(true)` to enclose it in braces.
Use `setAutoGenerateGuidKeys(false)` for manually assigned keys. Loading
existing rows preserves the supplied keys.

### Saving items in groups

`commitBatch(args)` posts one prepared item tree per iteration. The first
callback prepares an item and returns true to post it or false to skip it.
A null first callback always requests a post. The second callback runs
after each iteration and returns true to continue. Both receive the same
arguments object, including its optional caller-supplied `tag()`.

```java
var args = new BatchCommitArgs(a -> {
    tableSet.processInsert();
    tblItem.currentRow().set("Name", "Customer " + a.counter());
    return true;
}, (a, lastPostedId) -> a.counter() < 999);

BatchCommitResult result = tableSet.commitBatch(args);
```

The default transaction limit is 300 posts. This example commits groups
of 300, 300, 300 and 100. Pass a positive third constructor argument to
change the limit. A full group commits before the continuation callback.
A partial group commits after the callback returns false. The callback
receives the last posted ID even on skipped iterations, or null until
the first post. The ID can still be provisional.

`counter()` is the zero-based iteration index including skips.
`postCounter()` counts successful posts even if a later rollback undoes
them. Both reset on each call. Check `result.committedCount()` and
`result.lastCommittedIteration()` for confirmed progress. The latter is
-1 until a group commits. Keep source data for retries because continuing
after a post clears the working tree. Verify the database state before
retrying a group reported as `TransactionOutcomeUnknown`.

## Batch operations through DataModule

`module.commitBatch(args)` delegates transaction grouping to the table set.
Each requested post runs `endEdit()`, `setAuditValues()`, `checkCanCommit(false)`
and `committing(false)` in that order. Skipped iterations bypass these steps.
The module keeps `isCommitting()` true throughout the run. Transaction hooks
remain active. The single-item `committed()` hook does not run. Use the
returned `BatchCommitResult` for progress and failures.

Use `module.batchInsert(tblSource)` to import rows from outside the item
tree. Each insert clears the tree, so the module rejects its own item
table and every descendant, even when empty. Use an independent copy
to import rows from a detail.
Each iteration calls `insert()` and copies matching main-table fields by
name, ignoring case. The source retains its values and row states. Extra,
calculated, `NoInsertUpdate` and row version fields are excluded. Mapped
columns must have identical Java types. A mismatch throws before the first
insert. An empty source succeeds with zero posts.

Blank codes use the configured number series. Manual codes leave the
counter unchanged, so keep them distinct from future generated codes.
The default group size is 300 posts. If row 301 fails, the first 300
remain committed. Check `committedCount()` before preparing a retry.

## Generating item SQL

`TableDef.buildSql(mode)` validates the descriptor and returns a fresh
`TableSqls` for one table. It prepares SQL text without opening a connection.
For example, the customer definition above uses an integer key. With an
auto-increment database, attach the statements to its working table as follows.

```java
try (var tblCustomers = customer.createDescriptorTable()) {
    tblCustomers.sqls().assignFrom(customer.buildSql(OidMode.AutoInc));
    String selectOne = tblCustomers.sqls().selectRowSql();
    // Supply the :Id parameter when executing selectOne.
}
```

`selectSql()` and `selectRowSql()` read native fields and required left joins.
Joined columns use the same output names as the working table. A stored
snapshot replaces its joined source. Extra and calculated fields stay in memory.
`insertRowSql()` and `updateRowSql()` omit joined columns and fields marked
`NoInsertUpdate`. An empty write list produces an empty SQL string.
`updateRowSql()` and `deleteRowSql()` identify the row by its primary key.

Use `OidMode.Generator` to supply a generated integer key before insertion or
`OidMode.AutoInc` to let the database assign it. String keys are independent
of the mode and accept `OidMode.None`. Generate detail statements separately.

## Generating save statements from metadata

For a simple list backed by one database table, call
`SqlStatementBuilder.buildSaveSql(tbl, metadata)` with its `MemTable` and
`DbMetaTable`. The table names must match and both must contain the single
key configured on the memory table. The builder fills only missing
`insertRowSql`, `updateRowSql` and `deleteRowSql` statements.

Writes use shared columns in metadata order, excluding identity, computed
and read-only columns. A writable non-identity key is included in the insert.
Updates and deletes use the key in the WHERE clause. After a schema change,
reload the metadata and clear the statements you want to regenerate.

## Reusable SELECT statements

`SelectSqlParser` splits an ordinary SELECT into its outer clauses. It skips
quoted text, comments and subqueries in parentheses. Keep complex statements
such as leading WITH queries and top-level UNIONs as handwritten SQL.

```java
var customers = new SelectSql("select Id, Name from Customer where Active is not null and Active <> 0 order by Name");
var filtered = customers.clone();
filtered.setWhereUser("CountryId = :CountryId");
String statement = filtered.text();
```

The resulting WHERE is
`(Active is not null and Active <> 0) AND (CountryId = :CountryId)`. Supply
values through SQL parameters. The application defines the condition itself.
Call `checkDescriptor()` to require both SELECT and FROM.

`assign()` and `clone()` preserve the two conditions separately. JSON stores
the composed statement as `Text` alongside the descriptor identity. Parsing
that text restores the combined condition in `where()` and clears `whereUser()`.

## Business codes and number series

Register a provider using the `Code` of its series in `SYS_NUMBER_SERIES`.
Registration keeps the name in memory. The database row holds the pattern,
reset period and next number. Use `addOrUpdateCodeProvider` to reuse an
existing definition without changing its spelling or settings.

```java
DataRegistry.addCodeProvider("ORDERS");
var entry = new CodeProviderEntry("SO-{YYYY}-{XXX}-{XXX}", ResetPeriod.Year);
var date = LocalDate.of(2026, 5, 18);
String marker = entry.getResetValue(date);  // 2026
String code = entry.format(date, 123);       // SO-2026-000-123
```

`CodeProviderEntry` validates the pattern once. Each group of uppercase X
characters in braces consumes consecutive digits of one zero-padded number.
The number must be positive and fit the total width returned by
`numericDigits()`. Text outside braces is literal. Unknown tokens and
unmatched braces are rejected.

Use `ResetPeriod.fromValue(id)` to read a stored `ResetPeriodId`. Every
period except `None` requires a year token, either `{YYYY}` or `{YY}`.
The table shows the other required tokens and markers for 18 May 2026.

| ID | Period | Additional tokens | Reset marker |
|---:|---|---|---|
| 0 | None | None | Empty string |
| 1 | Year | None | 2026 |
| 2 | Semester | `{S}` | 2026-S1 |
| 3 | Quarter | `{Q}` | 2026-Q2 |
| 4 | Month | `{MM}` | 2026-05 |
| 5 | Week | `{WW}` | 2026-W21 |
| 6 | Day | `{MM}` and `{DD}` | 2026-05-18 |

For weekly resets both year tokens use the ISO week-based year. For example,
31 December 2018 and 1 January 2019 share the marker `2019-W01`.
Formatting alone leaves the counter unchanged. To assign a business code on
save, register the provider, create its active number series in the database
and configure a writable string field on the main table.

```java
orders.setCodeProvider("ORDERS");
orders.setCodeFieldName("OrderNumber");
```

The default field is `Code`. During `commit`, a new main row with a blank
code receives the next value just before posting. Manual values and existing
items keep their codes. Override `getCodeProviderDef()` to select another
series or return null to skip numbering. To customize formatting while
retaining rollback handling, override `getNextCodeLocked(transaction, provider)`.

The module uses the local date for numbering. It reads the series for
update, applies the reset rule and updates the counter in the item
transaction. The application transaction hook sees the assigned code
at `Post / Before` and the restored previous value at `Rollback / After`.
An unresolved reservation blocks another commit of the same row. Check
the stored item and reload before retrying. On SQLite, concurrent writers
can encounter `SQLITE_BUSY`. Retry the complete operation only after a
confirmed rollback.

## Registering named SELECT statements

`SelectDefs` holds named queries in registration order. A `SelectDef` describes
the query, presentation of its output columns and filters available to callers.

```java
var selects = new SelectDefs();
var customers = selects.add("DEFAULT",
        "select Id, Name, Active as IsActive from Customer", "Customers");
customers.displayLabels().put("Name", "Customer name");
customers.setColumnType("IsActive", DataColumnType.Boolean);
customers.columnTypes().put("Name", EnumSet.of(DataColumnType.Text, DataColumnType.Lookup));
customers.addFilter("CustomerName", "Name").setConditionOp(ConditionOp.Contains);
customers.addFilter("Enabled", "IsActive", DataFieldType.Boolean);
selects.checkDescriptors();
customers.validateBooleanFilterTypes(store);
```

Look up a query with `selects.get("default")`. Query names and output map
keys ignore case and retain their original spelling. Both maps are live.
`setColumnType` replaces a column's presentation flags with a single flag.
Use `DataColumnType.none()` for an explicit empty set. JSON represents the
flags as C# names such as `"Text, Lookup"` or `"None"`.

Descriptor validation checks names and filter definitions in memory. SQL
may be absent when a consumer supplies it later. The separate Boolean check
requires an integer result column for each Boolean filter. It uses the output
alias and skips metadata access when there are no Boolean filters. Passing a
`FieldDef` to `addFilter` carries over its title key and logical Boolean flag.

`defineFilters(store)` returns a new list of suggestions using the Avalon
output names Code, Name, Description, LastName, FirstName, Product, Customer,
Country, City, Date, Amount and Price. Name comes first, followed by the other
matches in alphabetical order. Unknown types, blobs and strings longer than
256 characters are excluded. Use distinct aliases for matching columns.
Integer columns alone do not imply Boolean filters.

For parameterized queries use `defineFilters(store, params)` and
`validateBooleanFilterTypes(store, filters, params)`. Pass null for
`filters` to check the registered filters. Keep search values in a separate
collection for each request so the shared definitions stay unchanged.

## Executing a registered SelectView

Register an independent query once during startup. The view checks access
when created and runs against the configured connection or the default one.

```java
var viewDef = DataRegistry.addSelectView("CustomersByCity",
        "select Id, Name, City from Customer order by Name, Id");
viewDef.setSecurityLevel(UserLevel.User);
viewDef.select().addFilter("Town", "City");

var view = DataRegistry.createSelectView("CustomersByCity", context);
try (var tblCustomers = view.execute(Map.of("Town", "Athens"))) {
    System.out.println(tblCustomers.rowCount());
}
```

Use `execute()` for the original SQL or `executeFiltered(JsonSelectFilters)`
for typed values, operators and ranges. Filters bind in declaration order
using the registered field names and default connectors. Unknown or repeated
names fail when filters are enabled. Declare `In` or `Null` explicitly to
offer those conditions. A range with only one bound fails validation.

On SQLite, give decimal expressions a numeric affinity when comparing
them with bound decimal parameters. For example, project
`cast(12.5 as numeric) as Price` instead of a bare numeric literal.

Only limits written into the query apply. A final ORDER BY moves outside
the filtered query unless it determines which rows an inner limit selects.
Updating the registration with `addOrUpdateSelectView` preserves its filters.

Register a subclass with `TypeStore` and supply its class name to customize
`prepareResult`. The view closes the original table on replacement or failure.
The caller closes the returned table, which carries the view name.

## Declaring SQL filters

Use the filter name for lookup and the field name for the SELECT output column.
If the field name is missing or blank, it follows the filter name.

```java
var filters = new SqlFilterDefs();
var years = filters.add("Year", "LogYear", DataFieldType.Integer,
        BoolOp.And, ConditionOp.Between);
filters.checkDescriptors();
years.setValue(2025).setValue2(2026);
years.checkDescriptorWithValues();
```

Named `add` overloads default to `And`. A standalone `SqlFilterDef` defaults
to `Or` and keeps that setting when added as an existing object. Both
default to `Equal`, the only comparison allowed for Boolean filters.

`Sys.toBoolean(value)` reads null and zero as false and every nonzero
integer as true. It also accepts Boolean literals and signed integer text.
New logical values use 0 and 1. Existing integer flags such as -1 and 2
retain their stored values. System definitions convert numeric Boolean
defaults to the descriptor literals `true` and `false`.

For a Boolean filter on `IsActive`, true selects
`(IsActive is not null and IsActive <> 0)` and false selects
`(IsActive is null or IsActive = 0)`. Neither predicate consumes a binding.
Choose All by omitting the filter. Ordinary integer equality still binds
the requested number. To sort preferred rows first, use
`order by case when IsDefault is not null and IsDefault <> 0 then 1 else 0 end desc, Name`.

JSON stores the declaration and omits both runtime values. Supply two
values for `Between`, an iterable or array for `In`, and no value for
`Null`. Validation checks the shape of the input for `In` without iterating it.

In JavaFX, pass a dedicated `VBox` to `SqlFilterPanelHandler` and call
`createFilterControls(filters)`. Pass the result of `collectValues()` to
`DataModule.listSelectAsync(select, values)`. Only complete criteria are
returned. Hidden upper bounds are ignored. Use `clear()` to reset the
editors or `createFilterControls(null)` to remove them.

## Formatting SQL filters

Use application-defined field names and operators. Bind search values through
`SqlParams`. The formatter treats field names as trusted SQL expressions.

```java
var filters = new SqlFilterDefs();
filters.add("Name").setConditionOp(ConditionOp.Contains).setValue("O'Brien");
String sql = "select Id, Name from Customer where CountryId = :CountryId";
var params = new SqlParams().add("CountryId", 1);
String condition = SqlWhereFilterFormatter.formatParameterized(filters, params, sql);
var tbl = store.select(sql + " and " + condition, params);
```

The result is `(Name like :Filter1)` without a WHERE keyword. The parameter
value is `%O'Brien%`. Existing wildcard characters retain their SQL meaning.
Generated names skip those in the supplied parameters and the optional SQL
text, ignoring case. The public formatter scans SQL with SQLite quoting rules.
An empty filter list returns an empty string. An empty `In` collection fails.
If formatting fails, the caller's parameters remain unchanged.

The internal list and view helper uses the selected provider's scanning rules.
With active filters it wraps the query, filters its output columns and moves
the final ORDER BY outside when possible. For example, projecting
`C.Name AS CustomerName` lets the helper rewrite `ORDER BY C.Name` as
`ORDER BY CustomerName`. Project simple sort columns explicitly on SQL Server.
Use output aliases for complex sorts that depend on inner table names.
An explicit row limit keeps its ordering inside the query. Without filters
the helper returns the original statement unchanged.

## Required columns in memory

`DataColumn.allowDbNull()` defaults to true. Use `col.setAllowDbNull(false)`
to require a value. A detached row can remain incomplete until attachment,
when keys and calculated values are available. An empty string is a value.
Invalid writes raise `NoNullAllowedException`.

Query loads keep existing columns and their nullability. Newly discovered
columns allow nulls even if JDBC reports a required source column, since
an outer join can still produce null. A later SELECT that omits an ordinary
column leaves its value null in each loaded row. An explicit requirement
on that column therefore causes the load to fail.

Enabling the constraint checks active rows and original values that
`rejectChanges()` could restore. Adding a required ordinary column to a
populated table needs a non-null default to initialize existing rows.
`MemTable` defers these checks until the outermost `endDataLoad()`.
As with length and uniqueness constraints, a failed load requires correction
or replacement of the loaded data.

## Selecting rows once

Both `DataTable` and `DataView` accept a string expression or a
`Predicate<DataRow>` for one-time selection.

```java
var allMatches = tbl.selectRows("Amount BETWEEN 100 AND 500");
var visibleMatches = ds.selectRows("Name LIKE 'Α%'");
var selected = ds.selectRows(row -> row.get(colAmount) != null && row.get(colAmount) > 100);
```

A table scans active rows in table order using current values, including
pending additions and edits. A view scans only its visible rows in display
order, respecting the current master, filter and sort. Selection leaves
the current row and view settings unchanged and publishes no events.
The returned list has fixed membership and order. Its elements are the
original rows, so later edits are visible through those references.

String expressions are parsed and bound once per call, even on an empty
source. A true result or a nonzero integer includes the row. False, zero
and null exclude it. For example, `tbl.selectRows("IsActive")` accepts
integer flags directly. Use `IsActive IS NOT NULL AND IsActive <> 0` for
a condition shared with System.Data.

Null or blank text selects the whole source. A null predicate is invalid.
Use `rows()` for all rows or `selectRows((String) null)` when specifying
the overload explicitly. An untyped `selectRows(null)` is ambiguous.

## Filtering a view

Use `DataView.setRowFilter(String)` for a persistent in-memory filter.
It replaces `filter(Predicate<DataRow>)`. Use `selectRows(predicate)`
for a one-time query. The filter language is the table expression language.

```java
ds.setRowFilter("IsActive <> 0 AND Amount BETWEEN 100 AND 500");
String activeFilter = ds.rowFilter();
ds.setRowFilter("");
```

The view binds a new expression once and evaluates it again as rows change.
An independent view linked via `setMasterSource()` applies the expression
within the current master relation and preserves the sort order. For a
`MemTable` work view, use `setUserRowFilter()` on the table to retain its
relation expression. A visible current row remains selected. Otherwise the view
selects the first match or clears the selection if no rows match.
A position change veto or an error parsing, binding or evaluating a
proposed filter leaves the previous filter in place.

The default is `""`. Null becomes `""` and whitespace alone imposes no
restriction. The getter preserves the assigned text, including whitespace.
Assigning identical text again does not refresh the view or raise an event.

For literal substring searches, escape the user's text before adding
wildcards and quotes. For example, a search for `50%` matches a literal
percent sign.

```java
String query = edtFilter.getText().strip();
ds.setRowFilter(query.isEmpty() ? "" : "Name LIKE '%" + DataView.escapeLikeValue(query) + "%'");
```

`escapeLikeValue()` returns an empty string for null and escapes apostrophes,
percent signs, asterisks and square brackets in a single pass. It supplies
only the contents of the quoted pattern.

Clear a filter or close its view before removing a column it references.
`clearRows()` keeps the filter. Clearing or replacing the table schema
resets filters on all its open views.

## Comparing table values

Text comparisons ignore case by default. A new `DataTable` captures
`Locale.getDefault(Locale.Category.FORMAT)`. A new `MemTable` uses
`Locale.ROOT`. Set the comparison rules before loading rows if a unique
column needs to distinguish keys such as `ABC` and `abc`.

```java
tbl.setLocale(Locale.forLanguageTag("el-GR"));
tbl.setCaseSensitive(true);
```

The same rules apply to `findRow()`, `selectRows()`, `lookup()`, unique
keys, expression comparisons and master-detail key matching. The comparer
ignores trailing ordinary and ideographic spaces. With case ignored,
`Σ` matches `ς` and `Ά` matches `ά`, while `Ά` remains distinct from `α`.
The JDK supplies the locale rules. Unicode ordering and equivalence can
vary between the JDK and .NET.

Changing either setting checks current and original keys and recalculates
both versions of computed values, including deleted rows. Validation or
calculation failure leaves the settings and rows unchanged. Success
refreshes views without changing row states. Schema and data copies retain
the settings. A detail inherits its master's settings on activation or
when attached to an active master. Later changes on the master reach the
detail on the next activation.

Names always ignore case. A case-only edit changes the stored value and
participates in change tracking. Caller-supplied predicates and comparators
keep their own semantics.

## Expression semantics

Use `col.setExpression("Quantity * UnitPrice")` to define a computed column.
An unattached column parses the expression immediately and resolves its
inputs when added. Changing a formula on an attached column recalculates
existing current and original values, including the baselines of deleted
rows. A failed calculation preserves the previous definition and values.
Computed columns are read-only and cannot be unique. Clearing the formula
restores the column default and leaves the column read-only until explicitly
unlocked. Remove dependent formulas before dropping their source columns.

On an attached row, `set()`, `fromObject()` and `copyFromRow()` recalculate
dependent columns from the proposed inputs. Exclude computed fields when
copying a row that supplies them. A failed calculation leaves the row
unchanged and sends no edit events.

Each successful edit publishes one `ColumnChanging` and one `ColumnChanged`
when notifications are enabled. Both carry the same `columnChanges()` list
of direct changes followed by changed results in dependency order. Read
that list for multi-column edits, where `column()` is null. A listener
changing the formula or making a nested edit can invalidate the pending
proposal. The listener's own changes remain in effect.

Detached rows keep their initial values until attachment. Calculations run
after key initialization and the `RowAdding` hook. `RowAdded` sees the
calculated values. If calculation fails, the row remains detached.

`loadRow()`, `loadObjectList()`, `assignRows()` and `selectTo()` calculate
the initial values before recording the baseline, including during a
nested data load. Positional input still needs one slot per column. Pass
null for computed slots. Map and SQL inputs may omit computed columns.
Any supplied values for those columns are replaced by the local formulas.
The SQL loader evaluates the incoming rows before discarding existing rows.

`clone()` and `assignSchema()` bind expressions after all destination
columns exist. `copy()` and `assign()` also preserve pending changes,
including the calculated values in current and original row versions.
Accepting changes records the current results as the new baseline.
Rejecting changes restores the baseline inputs and results together.

`importRow(source)` copies one row with its change state and available
versions. It ignores null and detached rows. Column names match without
regard to case. Missing columns use destination defaults, while explicit
nulls stay null. Numeric conversions to integer types must be exact.
Binary arrays are copied. The destination evaluates its own expressions
for both versions, including the last and original values of deleted rows.
Deleted rows go directly into `deletedRows()`. A `MemTable` preserves
incoming keys even when a different master is selected.

An internal binding step resolves all column names against a table, even
in branches that may never run. Each binding keeps its own column references
and can share the immutable syntax tree with a different table. A failed
attempt to bind another schema preserves the previous binding.

The internal expression manager orders calculations by dependency.
Changing a formula builds a separate plan and rejects cycles before the
caller replaces the old plan. Each evaluation returns temporary results
for all computed columns or just those affected by changed inputs.
For example, given `A = X`, `B = X + 1` and `Ratio = 1.0 / (B - A)`,
both A and B are recalculated before Ratio. No intermediate value is
written to the row.

The evaluator supports arithmetic, comparisons, SQL three-valued logic, `IS NULL`,
`IS NOT NULL`, `LEN`, `TRIM`, `SUBSTRING`, `IIF` and `ISNULL`.
`SUBSTRING` uses one-based positions. Text comparisons follow the table settings.

### Patterns, lists and ranges

```java
colMatch.setExpression("Name LIKE 'Α%' AND CountryId IN (1, 2, 3)");
colActive.setExpression("Day BETWEEN #2026-01-01# AND #2026-12-31#");
```

- `LIKE` and `NOT LIKE` accept `%` and `*` at the beginning or end of
  a pattern, including both ends. An interior wildcard such as `A%B`
  raises an evaluation error. An underscore is literal. Use `[%]`, `[*]`,
  `[[]` and `[]]` for literal wildcards and brackets. A text column can
  supply the pattern. A null left operand produces null.
- `IN` and `NOT IN` require a nonempty list of constant expressions.
  For example, `Amount IN (-1, 5 + 15)` is valid. Following System.Data,
  a null operand yields null and null list entries are skipped. Thus
  `2 NOT IN (1, NULL)` is true.
- `BETWEEN` and `NOT BETWEEN` are Java extensions. The range includes
  both endpoints and evaluates the tested expression once. The result
  follows the three-valued logic of `value >= lower AND value <= upper`.
  Use those comparisons for expressions shared with System.Data.

Write dates as `#2026-12-22#`. The parser also accepts invariant US dates
such as `#12/22/2026#`. A space or `T` can introduce a local time with
minutes and optional seconds, as in `#2026-12-22 14:30#` or
`#2026-12-22T14:30:45#`. The table locale does not affect parsing.
Quoted strings are never implicitly parsed as dates. A `LocalDate` compares
at midnight against a `LocalDateTime`. For an entire month of timestamps,
use a half-open interval such as `Stamp >= #2026-12-01# AND Stamp < #2027-01-01#`.

### Numeric and logical evaluation

Expressions read `Byte` and `Short` columns as signed `Integer` operands.
The original values and column types stay unchanged.

An integer literal uses `Integer` or `Long` when its magnitude fits.
Larger magnitudes use `BigDecimal` because the parser applies a leading
minus sign separately. For example, `[K] = -9223372036854775808` matches
`Long.MIN_VALUE` and excludes its neighbor. Use integer literals for exact
key comparisons. An exponent or an explicit `Double` operand introduces
floating-point arithmetic.

Numeric promotion follows `Integer`, `Long`, `BigDecimal`, then `Double`.
Integer division produces a `Double`. Remainder requires integer operands.
Conversion to integral columns rounds ties to the nearest even integer and
checks the range. Integer overflow and non-finite floating-point results
raise evaluation errors. In a condition, zero is false and any other
integer is true. Calculated Boolean results use 0, 1 or null.

The following choices differ from .NET DataColumn expressions.

- Decimal addition, subtraction and multiplication are exact. Decimal
  division uses DECIMAL128 (34 significant digits, HALF_EVEN).
- `FALSE AND NULL` is false and `FALSE OR NULL` is null in either order.
  `NOT NULL` is null. Use `IS NULL` to test for a missing value.
- Division or remainder by zero fails for non-null numeric operands.
  A null operand propagates null.
- `IIF` evaluates only the selected branch. A null condition selects the
  false branch. `ISNULL` evaluates its fallback only if needed. Syntax is
  checked throughout the expression, including branches that are skipped.

For example, `IIF(Quantity <> 0, Amount / Quantity, 0)` returns zero for
zero or null quantity without attempting division.

## Registering lookups and locators

Register shared definitions during application startup. Lookups and locators
have separate name collections, so both can use the same name.

```java
DataRegistry.addLookup("Country").setTableName("Country");
var locator = DataRegistry.addLocator("Country");
locator.addFields("Id", "Code", "Name");
locator.addResultFields("Id", "Code", "Name");
locator.checkDescriptor();

var source = DataRegistry.lookups().get("Country").create();
var definition = DataRegistry.locators().get("Country");
```

Registration rejects duplicate names regardless of case. To extend an
existing definition, use `addOrUpdateLookup(name)` or `addOrUpdateLocator(name)`.
These methods preserve the original spelling, instance and settings, creating
a new definition only when the name is absent.

## Lookup choices

Each call to `LookupDef.create()` produces an independent source. The first
`getList()` loads its choices. The default value and display columns are
`Id` and `Name`.

```java
var countries = new LookupDef();
countries.setName("Country");
countries.setSqlText("select Id, Name, Code from Country order by Name");
countries.setUseNullItem(true);
var source = countries.create();
var choices = source.getList();
var selected = source.findItem(15);
if (selected != null) {
    System.out.println(selected.row().get("Code"));
}
```

The source checks the table name, trusted SQL text and registered enum type
in that order. With none specified, it checks for a table matching the lookup
name on the configured connection. Use SQL text for quoted identifiers.
You can also call `loadFrom(tbl)` or `loadFrom(UserLevel.class)` directly.
Enums use a public instance method `int value()` when available and otherwise
use their ordinal. Prefer explicit codes for persisted values.

`clearList()` leaves the mutable list empty. `reload()` reads the configured
source again and updates the same list. For custom loading, override
`reload()` in a public `LookupSource` subclass with a public no-argument
constructor, register the class with `TypeStore` and set `className` on
the definition. Register named enum types with `TypeStore` as well.

## Locator definitions

A locator definition describes a table or a SELECT, the fields to search,
the columns to return and the subset to display. Validation runs in memory.

```java
var locator = new LocatorDef();
locator.setName("Product");
locator.setOrderBy("Name").setMaximumResultCount(50);
locator.add("Id", DataFieldType.Int64);
locator.addFields("Code", "Name");
locator.addSearchFields("Code", "Name");
locator.addResultFields("Id", "Name");
locator.addListVisibleFields("Name");
locator.setAllowedActions(EnumSet.of(LocatorActions.ShowList, LocatorActions.View));
locator.checkDescriptor();
```

Here users can search by code even though the results omit it. Every visible
field must appear in the results. Without explicit search fields, the locator
uses string fields other than the key. Multi-row searches inherit the single-row
selection unless explicitly configured.

The collection accessors such as `resultFields()` return live declarations.
Methods such as `getSearchFields(true)` and `getListVisibleFields()` return
independent copies after applying defaults.

## Executing a locator

Pass a definition directly or register it and set the locator name in the
request context. The following search uses the product definition above.

```java
var request = new LocatorRequest();
request.setSearchTerm("Coffee");
request.setSearchField("Name");
try (var result = Locators.execute(locator, request)) {
    if (result.hasSingleResult()) {
        var row = result.table().rows().getFirst();
        System.out.println(row.get("Name"));
    } else if (result.hasTooManyResults()) {
        System.out.println(result.message());
    }
}
```

For a registered locator, use `request.setContext(new LocatorContext("Product"))`
and call `Locators.execute(request)`. A missing registration returns
`InvalidContext`. A non-null key takes priority over all text criteria.
A blank term browses the source. Otherwise the engine trims the term,
checks the minimum length and searches for literal substrings in the
declared text fields. Use `setMultiRow(true)` for the multi-row field set.
A short term or a field outside the allowed text fields returns
`InvalidRequest`. The database collation determines case sensitivity.

The source can be a table, a SELECT or a WITH query. Use application-defined
SQL and put user values in the case-insensitive context map. For example,
a source with `where CompanyId = :CompanyId` reads the value supplied by
`request.context().params().put("CompanyId", companyId)`. The source must
apply this restriction itself. The application can set `ConnectionName`
to choose a registered connection. The default engine reserves
`TripousLocatorValue` for the key or search pattern. Neither reserved name
can be used as a parameter in the source SQL or sort expression.

Declare `locator.addParameter("CompanyId", DataFieldType.Integer, "CompanyId")`
to read the value from the edited row. JavaFX editors, grids and reference
key resolution capture these inputs automatically. Other callers can use
`request.setContext(LocatorContext.fromRow(locator, row))`. Every declared
input must appear in the default engine's source SQL. Missing, null or blank
inputs return `NoResult` without executing SQL or allocating a table.

Use `setOrderBy("Name, Id")` for a stable order. The engine includes the key
in the projection and reads at most one row beyond the configured maximum.
An overflow returns `TooManyResults` without a partial table. A query that finds
no matches returns `NoResult` with an empty table. `SingleResult` and `MultipleResults` expose the
table and its work view. Closing the result releases the table, so apply
any mapping while the result is open.

Register a public `Locator` subclass with `TypeStore` and set its class name
on the definition to customize `createStore`, `getSql` or `execute`.
A custom engine may supply an application-owned object list or explicitly
report `Error`. The default engine propagates SQL exceptions.

## Mapping a locator selection

Use the product locator above to copy a selected product into an order line.
Build the plan once for each reference field.

```java
var line = new TableDef();
line.setName("OrderLine");
line.addInt64Id();
var reference = line.addInt64("ProductId");
line.addString("ProductName").setSnapshotOf("P.Name");
line.addJoin("ProductId", "Product", "P").addString("Name");

var mapper = new LocatorMapper();
var plan = mapper.createPlan(locator, line, reference);
mapper.apply(plan, productRow, lineRow);
```

The key maps to `ProductId` first. The joined `Name` maps to its local
snapshot `ProductName`. Without a snapshot, the mapper uses the projected
join column. Result fields outside the direct join can match local fields
by name or alias. The first mapping to each destination wins.

A missing result column leaves its destination untouched. Calling
`mapper.apply(plan, null, lineRow)` clears writable, nullable destinations.
Assignments use ordinary row setters in plan order. If a setter fails,
earlier assignments remain in the row.

## Log entries

The optional Maven module `tripous-logging` exports `tripous.logging` and depends
only on the core `tripous` module. It can format events without JDBC or JavaFX.

```java
var entry = new LogEntry("Orders", "Save", "1", LogLevel.Info, null,
        "Saved order {Id}", Map.of("Id", 42));
String json = entry.asJson();
```

`asJson()` serializes a `LogRecord` with the captured UTC timestamp and formatted
diagnostics. The original throwable remains on the entry. Avoid putting secrets
in message text or named properties, which appear even outside debug mode.

### SQL diagnostics

`SqlStore` sends prepared statements through `Sys.logInfo()` when
`Db.settings().logSqlStatements()` is enabled. Enabling
`logSqlParameterValues()` as well includes values in JDBC binding order.
These values may contain sensitive data and reach the UI callback too.
Statement logging and capture skip commands containing the configured
`DbIni` table name anywhere in the text, ignoring case.

```java
var statements = new ArrayList<String>();
var customers = SqlStore.captureSqlStatements(
        () -> store.select("select * from Customer"), statements::add);
```

Capture requires statement logging and receives prepared SQL before
execution, without appended bindings. SQL literals remain visible.
Nested captures temporarily replace the consumer. The JDK 25 scoped
binding does not propagate to ordinary executor tasks.

`SqlStore` forwards execution errors and `SqlTransactionContext` forwards
cleanup errors through `Sys.logError()` regardless of those switches.
Applications can install their own `Sys` callbacks or use the optional logger.
Without callbacks, these diagnostics have no output.

At the command boundary the store logs and throws the same
`TripousSqlException` or `TripousRuntimeException`. The original exception
remains available as the cause, including driver-specific details.
The SQL wrapper preserves the SQL state and vendor code. Catch the wrapper
when inspecting diagnostic data or checking the original exception subtype.
The `SQL Statement` entry contains the original SQL even when statement
logging is off. Only `logSqlParameterValues()` enables `Parameter: Name`
entries in exception data. Binary values there appear as `byte[n]`.

### Duplicate key errors

Use `info.getSqlProvider().isUniqueConstraintViolation(error)` with a
`SQLException` from that connection. Each provider checks its own driver
codes, including chained JDBC exceptions and wrapped causes. A general
integrity constraint error is insufficient. SQLite needs the extended
result because JDBC code 19 also covers other constraints.

Ordinary `execSql()` calls log and throw duplicate key errors as usual.
The package-private `SqlStore.insertOrGetDuplicate()` lets a caller that
can resolve a conflict defer error logging. It returns null on success
or a `TripousSqlException` with the driver cause and SQL diagnostics on a
duplicate. The caller owns the transaction, must roll it back before
recovery and must report any unresolved duplicate. Other failures are
logged and thrown immediately.

### Asynchronous delivery

Call `Logger.initialize()` once at startup to connect the logging callbacks in
`Sys`. The application chooses its listeners separately.

```java
Logger.initialize();
var console = new LogListener() {
    @Override
    public void processLog(LogEntry entry) {
        System.out.println(entry.asLine());
    }
};
try {
    Sys.logInfo("Application started");
} finally {
    console.unregister();
    Logger.flush();
}
```

The default listener constructor registers immediately. A subclass with state
should call `super(false)` and then `register()` after initializing its fields.
Each submission captures the current listeners. A single daemon worker calls
them in order, even if they unregister before delivery.

Call `Logger.flush()` during controlled shutdown, outside the worker. It waits
for earlier listener calls to return. A listener can fail or schedule further
work, so completion alone does not guarantee durable storage.

### Logging from a listener

Each queued entry carries the path of listener instances that produced it.
If A logs while processing an entry, the nested entry skips A. If B handles
that nested entry and logs again, the next entry skips both A and B. Other
branches and independent callers can still reach both listeners. Identity
checks use the listener instance even when two listeners compare equal.
This prevents cycles along a delivery path without limiting message volume.

`SyncedLogListener` carries the path into its hook and event subscribers.
In a custom listener, call the protected `captureContext` inside
`processLog` before submitting work to an executor. For example, a listener
with an application-owned `executor` can report a failed write as follows.

```java
@Override
public void processLog(LogEntry entry) {
    executor.execute(captureContext(() -> {
        try {
            writeEntry(entry);
        } catch (IOException failure) {
            Logger.error(failure);
        }
    }));
}
```

Ordinary executor submissions do not automatically carry the logger path.
The wrapper restores the previous path even when the action throws.
`Logger.flush()` waits for deliveries already queued when called. Posted
tasks and entries queued later can still be pending.

### Global log settings

`Logger.settings()` returns a shared view of the logger. Subscribers receive
notifications for effective changes through this view, including file loads.
Direct calls to Logger setters are visible without raising notifications.

```java
var settings = Logger.settings();
settings.load();
settings.setMinLevel(LogLevel.Warning);
settings.setRetainDays(21);
settings.save();
```

The default file is `LogGlobalSettings.json` in the application folder.
Use `load(Path)` and `save(Path)` for a specific file. The JSON stores
`LogFolderPath` as plain path text and `MinLevel` as an enum name.
A missing file leaves settings unchanged. An existing partial file resets
omitted settings to their type defaults before applying the logger's limits.
In particular, omitting `Active` or `MinLevel` disables logging through
`false` or `None`, respectively.

### Log sources and scopes

Each `LogSource` has its own scope stack, shared by every thread using that
instance. Create a separate source for each concurrent request that needs
independent scopes.

```java
var source = Logger.createSource("Orders");
try (var scope = source.beginScope("Save", Map.of("RequestId", "A17"))) {
    source.log(LogLevel.Info, "Saved order {Id}", Map.of("Id", 42));
}
```

Only the current scope contributes properties. Event parameters format the
message first. Scope properties then override matching keys in the entry.
Closing the handle removes its own scope, even when the block throws.
For manual scope management, pair `enterScope()` with `exitScope()` in a
`finally` block. The initial `Default Scope` always remains available.

### Delivering entries on a UI thread

Pass the application's dispatcher as a JDK `Executor`. For example, a JavaFX
application can update a text area directly from the callback.

```java
var listener = new SyncedLogListener(Platform::runLater);
Consumer<LogEntryArgs> append = args -> textArea.appendText(args.entry().asLine() + "\n");
listener.addEntryListener(append);

// When the view closes
listener.removeEntryListener(append);
listener.unregister();
```

The executor controls callback timing and order. Each task calls
`processLogSynced(entry)` before notifying current subscribers.
`Logger.flush()` waits for submission. The UI may still have pending tasks.
Unregistering stops new events. Already queued tasks can still run, so
remove the subscriber when disposing its view.

### Rotating log files

`FileLogListener` registers itself after construction. Keep the listener for
the lifetime of the application and unregister it during shutdown.

```java
Logger.initialize();
var files = new FileLogListener(Logger.logFolderPath(), "Orders.log");
try {
    Sys.logInfo("Orders started");
} finally {
    files.unregister();
    Logger.flush();
}
```

`WriteLineFile` creates a timestamped UTF-8 file on the first nonblank line.
The default threshold is 512 KiB, including the header and line separators.
When a line pushes the size over the threshold, the next line starts a new
file. Periodic cleanup uses local calendar days and file creation times.
It skips the current file and only considers regular files matching the
timestamp and base name for this writer.

## System log table

The first version of the system schema defines the following column order for `SYS_LOG`.

```text
Id, LogYear, LogMonth, LogDayOfMonth, LogTime, LogUser, LogHost,
LogLevel, LogSource, LogScope, LogEventId, LogMessage
```

The `Log` prefix reduces the risk of conflicts with reserved SQL words across
providers. `LogTime` stores a UTC timestamp in `yyyy-MM-dd HH:mm:ss.SSS` format.
Creating the table does not enable database logging.

### Sending log entries to the database

Add the optional Maven dependency `tripous:tripous-data-logging` using the
same version as the other Tripous modules. Modular applications declare
`requires tripous.data.logging;`. Import `tripous.data.logging.DbLogListener`
and `tripous.logging.Logger`. The two underlying libraries remain independent.

```java
Logger.initialize();
// Register the connection and install the system schema before subscribing.
var database = new DbLogListener("Main");
database.register();
try {
    Logger.info("Application started");
    // Run the application.
} finally {
    database.unregister();
    Logger.flush();
}
```

The no-argument constructor uses the default connection. Both constructors
leave registration to the application. The listener has a private writer
definition and works without a registered `SysLog` reader. The reader's
administrator access policy is unchanged.

Each delivery opens a fresh `SysLogDataModule` on the logger worker and
appends one entry in its own transaction. The listener uses UTC for the
date fields and stores `LogRecord.messageFull()` in `LogMessage`, including
properties and exception diagnostics. A failed delivery leaves other
listeners active. A file listener can record the same events when the
database is unavailable.

## Describing SELECT output

Use `SqlStore.getSelectSqlSchema` to inspect the columns returned by a SELECT.
The result includes aliases and repeated labels in projection order. Use
`DbSchema` for the physical tables, keys and constraints of a database.

```java
var params = new SqlParams().add("CountryId", 1);
var columns = store.getSelectSqlSchema(
        "select Id, Name as CustomerName from Customer where CountryId = :CountryId", params);
SqlResultColumn colName = columns.get(1);
```

For a statement without parameters, pass just the SQL text. Both overloads
return an immutable list. Each column has a `name()`, a Java `dataType()`
and a `columnSize()` based on the driver's reported precision. For text this
is normally a character count. For numeric types it can be a digit count.
Zero means that no positive precision was available. An unknown Java type
is `Object.class`, as for some SQLite expressions.

The store opens its own transaction and asks the prepared statement for
metadata. It never loads rows to infer missing types. A driver that cannot
describe the statement causes the operation to fail. For MySQL only the
metadata connection requires server-side preparation and disables fallback
to client-side emulation. Ordinary queries retain the application's options.

The read-only server tests use the same `TRIPOUS_TEST_*_CONNECTION_STRING`
variables as the scalar checks. They use derived tables and require no DDL.

## Reading database metadata

For a named `DbConnectionInfo`, `schema()` returns a shared `DbSchema` without
opening a connection. Names are case-insensitive. The first registration
supplies the connection settings.

```java
var schema = connectionInfo.schema();
schema.load();
for (var table : schema.tables()) {
    System.out.println(table.name());
}
```

Repeated calls to `load()` reuse the loaded metadata. Call `schema.reload()`
after changing the database structure. If another thread can reload or
unload the schema, synchronize on `schema` while reading its mutable lists.

## Run the demo

With JDK 25, run these commands from the project directory.

```sh
mvn install
mvn -pl Demos/tripous-desktop-demo javafx:run
```

In IntelliJ IDEA, open the root `pom.xml` as a Maven project and select **Customer Demo** from the Run/Debug configurations. This configuration starts `CustomerDemoLauncher` and enables native access for the `javafx.graphics` module.

Use the **Theme** selector next to the Customers heading to preview all
six desktop themes. The demo starts in Dark and keeps the choice for the
current session. It runs without a configuration database.

Open **Notifications** to preview a single notification or choose
**Show all four** to see how the notes stack. Click a note to keep it open.

Select a customer, edit the name in the text field, and leave the field. You can also edit the name by double-clicking its cell in the grid. Click the **Name** column header to sort. If editing a name changes its position in the sorted grid, the same record remains selected.

The **Filter by name** field filters the grid as you type. The current record stays selected while it remains visible. If the filter hides it, the first visible row becomes selected. When there are no matches, the fields are cleared.

Use **First**, **Previous**, **Next**, and **Last** to move through the visible customers. The **Contacts** grid shows the contacts for the current customer.

Enter a contact name and click **Add contact** to add it to the selected customer. The customer key is filled in automatically.

Click **Edit customer** to edit the name and notes in a modal dialog. **OK** applies the active editor and copies the changes back to the customer row. **Cancel** or Escape closes the dialog and discards its draft.

The customer fields include an **Active** check box, a **Notes** editor, and two controls for **Country**. Choose a country in either control and the other follows. **Revert changes** restores the last accepted customer values in all editors.

The customer name field uses `Binder.bind(edtName, dsCustomers, colName)` from the `tripous-desktop-fx` module. The binding follows the current customer and applies edits on focus loss.

## Run the unit tests

Run `mvn test` from the project directory. The JUnit tests under `Tests/tripous-tests` exercise the public API of the core and data libraries.

## Desktop form definitions

Register a form in `tripous.desktop.fx.DesktopRegistry` using its own
name, the data module name and the navigation group.

```java
FormDef form = DesktopRegistry.addForm("Customers", "Customer", "CRM");
form.setSecurityLevel(UserLevel.User);
CommandDef show = form.createShowCommand("customers.png");
```

`DesktopRegistry.forms().get("customers")` returns the same definition.
Duplicate names are rejected regardless of case. Use `addOrUpdateForm`
to update a registration in place. Null arguments preserve existing
properties. Explicit `false` and `UserLevel.None` reset read-only mode
and the access requirement respectively.

The synchronous command targets the form by name. Its title, image and
security level are captured when the command is created. The host supplies
the action. The read-only setting controls presentation. Module permissions
still apply to data operations.

Pass a registered system module to the matching desktop registration, for
example `SystemFormDefs.registerLanguages(SystemDefs.registerLanguagesModule("Main"))`.
The form inherits the module title key and security level. The language
code is editable only during insertion.

`SystemFormDefs.registerAppUsers()` registers `SysAppUsersForm` for profile
editing. Active Admin and God users on a local module can use the Home
menu to create a standard user from the list or reset the open profile's
password while editing. Ordinary Insert and Delete commands are unavailable.

Open `ResourceTranslationsForm` with a registered connection name in
`FormContext.tag()` and an Admin or God user context, or supply a
`ResourceTranslationSource` whose service handles authorization. Each
load returns a fresh table owned by the form. The language selector uses
the `LanguageId` column property to retain the selection after a reload.

Edit a cell directly or use **Edit Translation** for the split multiline
editor. A blank value clears only the selected translation. **Delete
Resource** asks for confirmation before removing the key in all languages.
Failed inline saves open the editor with the draft available for retry.

### Data form context

Use `DataFormContext.create(name)` to initialize a local module, or pass
an existing initialized module with `create(name, module)`. Use
`createWithDataSource(name, source, caller, finder)` for session-specific
definitions and a local or remote source. Each context creates one registered
`DataForm` on the JavaFX thread. Set a single `startAction`, a typed `rowId`
and an `EnumSet<DataFormAction>` of excluded actions before opening.
`showFormModal` returns the context after closure. Release a locally created
module after consuming its result. Supplied sources remain caller-owned.

Use `FormDef.create()` or `DesktopRegistry.createDataForm(name)` to construct
an unbound form. During setup, `DataForm` creates both toolbars, the list
and filter panels and the registered `ItemPage`. Override `createToolBar()`,
`createSelectListToolBar()` or `createItemPanel()` to customize the layout.
Closing the form releases its bindings and work table listeners.

`isInListState()` reports whether the form is in List mode. `isEditableForm()`
accounts for both the form definition and the opening's read-only flag.
`isListEmpty()` checks the underlying table, even when filters hide all rows.
It returns true when the table is unavailable.

List focuses Refresh List. Insert and Edit focus the first visible editable
field. Override `isEditableFocusControl()` to recognize a custom editor.
Tab and Shift+Tab wrap inside the item panel. Detail grids finish their
own cell navigation before focus leaves the grid.

Use `canExecute(action)` and `execute(action)` on the JavaFX thread. A blocked
request does nothing. An unavailable initial List, Insert or Edit fails setup.
Override `executing()` to veto an action and `executed()` to observe success.

Use Show FactBox in the Home menu to toggle the item inspector.
Copy FactBox copies its available sections even when the pane is hidden.

After a successful commit, the form sends `DataModule.Saved` with
`ModuleName`, `Id` and `WasInsert`. A listener failure shows a warning
while the save still completes successfully.
A matching `DataModule.Saved` or `Document.Posted` marks the list for
reloading on the next List action, even during a pending query.

Changing the `SelectDef` rebuilds the filter controls and marks the list dirty.
`List` reuses clean results. `RefreshList` and the sidebar Execute button
always query the source. Refresh restores the selected key when present,
falling back to the first visible row. Clearing filters leaves the current
results in place until the next query. A failed query retains the previous
column metadata and selection. A pending selection target is applied
only after a successful load.

Nonmodal forms check unposted field and detail input before discarding
changes. Insert leaves an active draft in place.
Save validates pending field and detail edits before committing without
reloading the item. A successful save enters Edit. In a nonmodal form,
cancelling a changed edit restores the item and keeps it open. Cancelling an
insert returns to the list. Delete uses the selected row version when present
and refreshes the list before accepting another command.

Modal OK returns the selected list key in `resultData()`, falling back to
`lastCommittedId()` when no key is selected. The dialog close button follows
Cancel, including confirmation for pending field or detail cell edits.

### Opening an application form

An `AppForm` is a JavaFX `BorderPane`. Create one `FormContext` per opening.
Pass a form class with a public no-argument constructor, or a name already
registered in `TypeStore`. The context keeps one instance. Its identifier
defaults to the class name and its title defaults to the identifier.
Supply the caller explicitly when needed.

On the JavaFX application thread, a host can open a form in an empty tab.

```java
var tab = new Tab();
pager.getTabs().add(tab);
var context = FormContext.create(AppForm.class, FormDisplayMode.TabItem)
        .setFormId("Tools").setTitle("Tools").setParentControl(tab);
AppForm form = context.createForm();
CompletionStage<Void> ready = form.setup(context);
```

Setup calls the protected `setup()` hook, registers the form with
`Broadcaster`, attaches the host and calls `formInitializing()`,
`formInitialize()`, `formInitialized()` and `start()` once. The default
`formInitializing()` processes the context options. Observe the returned
stage for startup failure. Avoid waiting on the JavaFX thread. A failed
opening releases its host and listener. Switching tabs preserves the
form and its subscriptions. Notifications from other threads are dispatched
on the JavaFX thread and ignored after closure.

Override `registerBroadcaster()` and `unregisterBroadcaster()` to customize
subscriptions. Call the base methods to retain the default listener.
Registration follows successful `setup()`. Temporary visual detachment
and rejected close requests leave the subscription active. Final closure,
a subsequent startup failure or hiding the host window ends it. JavaFX
reports both window closure and an explicit `hide()` as `WINDOW_HIDDEN`.
When a tab is removed directly, the form checks membership on the next
JavaFX event turn. Reinserting it synchronously preserves the opening,
including when moving it to another window.

Use `closeForm()` to request closure. All close requests pass through
this overridable method. Delegate to `super.closeForm()` for the single
`canCloseForm()` check and cleanup. Inside `canCloseForm()`, inspect
`pendingModalResult()` to distinguish Ok, Cancel (including Escape) and
None (direct close). A veto or an exception clears the pending request.

### Shared JavaFX services

Set `Ui.setMainWindow(stage)` when the host creates its main window. Clear it
with `Ui.setMainWindow(null)` when the host releases the window.
`Ui.getParentWindow(caller)` returns only the caller's actual window.
`Ui.getOwnerWindow(caller)` falls back to the main window and then the
focused stage. Call UI operations on the JavaFX application thread.

Use `Ui.post()` from any thread to queue a `Runnable` or a supplier of a
`CompletionStage`. Both start on JavaFX, even when posted from JavaFX.
Asynchronous failures reach the JavaFX thread's uncaught exception handler.
`Ui.showWaitCursor(action, caller)` executes a synchronous action and restores
the previous scene cursor in a finally block. It still runs the action when
there is no scene or the cursor is bound. Keep long operations off JavaFX.

```java
Ui.openFileDialog(btnOpen, "csv", ".txt").thenAccept(path -> {
    if (path != null) {
        openDocument(path);
    }
});
```

`Ui.openFileDialog()` and `Ui.saveFileDialog()` schedule a native JavaFX
file chooser and return a `CompletionStage<String>`. The result is the
selected absolute path, or null on cancellation or when no owner exists.
The save dialog suggests `file` with the first usable extension. The picker
does not write the file. Pass null as the caller to use the default owner.

`Ui.expandAll(tree, expanded)` handles every branch and keeps a hidden root
expanded. The overload accepting a `TreeItem` changes only its descendants.

### Desktop language for applications without accounts

After setting up the system schema and default connection, call
`Ui.initializeLocalLanguage()` once at startup. This registers `Ui.Language`
under Appearance at system scope and loads the stored language, if present.
Use `Config.setApplicationValue(Ui.LANGUAGE, "el-GR")` to save a change.

The setting changes the JVM-wide `Locale.Category.DISPLAY` default. The
default `SysStrResLocalizer` uses it on subsequent lookups. Refresh existing
labels explicitly. Number and date formats continue to use
`Locale.Category.FORMAT`. Clearing the setting restores the display locale
captured when `Ui` was initialized. A malformed or unavailable language tag
leaves the active locale unchanged and sends a diagnostic to `Sys.uiLog()`.
For separate user sessions, pass a session-specific culture supplier to
`SysStrResLocalizer` instead of changing the JVM default.

### Reading JavaFX controls

`Strings.trim(text)` removes leading and trailing whitespace using the same
rules as .NET `String.Trim()`, including nonbreaking spaces. It preserves
internal spacing and returns an empty string for null. Both `InputBox` and
`TripousFxExtensions` use this helper.

`TripousFxExtensions.getText()` trims text and reads pending edits in editable
combo boxes. `getTextAsLines()` skips empty lines. `asInt(edt, fallback)`
returns the fallback for missing, invalid or overflowing input and preserves
a valid zero. `getValue()` returns false for an indeterminate check box.
`getTextAlignment()` accepts a Java class or a `DataFieldType`.

### Desktop themes

The standard names are Default, Light, Dark, Slate, Forest and Coffee.
Default follows the color scheme reported by JavaFX and responds to
system appearance changes. Slate, Forest and Coffee use the nine palette
colors from the corresponding Avalonia themes.

Initially only Default is enabled. To enable the standard set and switch
the application appearance without a database, run this on the JavaFX thread.

```java
Ui.setSupportedThemes(Ui.standardThemes());
Ui.applyTheme("Forest");
```

`Ui.normalizeThemeName()` matches the enabled names ignoring case and falls
back to Default. The first call to `applyTheme()` starts observing JavaFX
windows. Each scene receives a palette and the shared control stylesheet.
Switching themes updates open windows, including dialogs and popups. New
windows and replacement scenes inherit the current theme. Application
stylesheets keep their order and can override the shared rules.

For persistent preferences, register the setting once when building the
registry. Use the configured selector after setting up the default database
connection and system schema.

```java
Ui.registerThemeSetting(EnumSet.of(ConfigScope.System, ConfigScope.User));
Ui.initializeConfiguredThemeSelector(cboTheme, userContext);
```

The selector enables all standard names, applies the stored preference and
saves subsequent changes through `Config`. Omit the context to write the
application preference. A user context writes a user override. Reinitializing
the same selector replaces its old context. A failed write restores the
previous choice and reports the failure on the JavaFX thread.

`Ui.getConfiguredTheme()` resolves the `Ui.Theme` setting and returns Dark
for an unknown stored name. `Ui.saveConfiguredTheme()` saves before applying
the selected theme. Both methods have overloads accepting a user context.

### Desktop settings

`Ui.settings()` returns the shared `UiGlobalSettings` instance. It raises
property change notifications with Java property names. Loading updates the
same object, so subscriptions survive a reload.

```java
var settings = Ui.settings();
settings.load();
settings.setFormMemoRowCount(4);
settings.setFormImageStretch(ImageStretch.Uniform);
settings.setShowDataFormLog(true);
settings.save();
```

By default the file is `UiGlobalSettings.json` in the application folder.
Use `Ui.setUiGlobalSettingsFileName()` to change the name or pass a `Path`
to `load()` or `save()`. The JSON uses PascalCase keys, named image stretch
modes and `#AARRGGBB` notification colors. A missing file leaves the current
settings intact. In a partial file, omitted fields follow the C# population
rules. For example, an omitted image stretch becomes `None` and omitted
visibility flags become false. A fresh instance starts with `Uniform` and
both the data form log and fact box pane enabled.

Automatic sizing uses the visual width of the main window's screen in
JavaFX logical pixels, with a fallback of 1024. It reserves 350 for the
sidebar and chooses three columns when the remainder exceeds 1100, two
otherwise. Automatic width uses that calculated count even when the form
column count is set explicitly. Set the count or width to zero to restore
automatic sizing. Read screen-dependent values on the JavaFX thread.
Saving writes the effective dimensions, including calculated defaults.

### Opening a modal application form

Call `AppFormDialog.showModal()` on the JavaFX application thread. Pass the
calling control or window to identify the owner.

```java
var request = FormContext.create(CustomerForm.class, FormDisplayMode.Dialog, btnEdit)
        .setTitle("Customer");
CompletionStage<FormContext> result = AppFormDialog.showModal(request);
```

The dialog opens without blocking the JavaFX thread. The stage returned by
`showModal()` completes with the same context after the form's `closed()` hook.
Opening and startup failures complete it exceptionally. The dialog uses the
owner returned by `Ui.getOwnerWindow()` and centers over it. Without an
owner, it uses application modality. The initial size is 960 by 640 and the
minimum is 800 by 500.

For manual hosting, supply a JavaFX `Stage` as the context's parent and
configure its ownership and modality before showing it.
Calling `setModalResult(ModalResult.Ok)` or pressing Escape to cancel
publishes the outcome and invokes `passResultBack()` only after approval.
A veto leaves the outcome and payload untouched. The same request can be
retried. Read `context.result()` and `context.resultData()` after closure.
Use the form's close API for programmatic requests. Forcibly hiding the
window bypasses validation and releases the form without a modal result.

### Opening a standalone dialog

Extend `DialogWindow` for a standalone JavaFX dialog. Give the subclass a
public no-argument constructor and set its scene there. Call `showModal()`
on the JavaFX application thread. The dialog uses the same owner selection
as `AppFormDialog` and completes with a `DialogInfo` when the window closes.

```java
CompletionStage<DialogInfo> result =
        DialogWindow.showModal(CustomerDialog.class, customer, btnEdit);
```

The two-argument overload with a JavaFX `EventTarget` treats it as the caller.
When input is omitted or null, `inputData()` returns the request itself.
To pass a JavaFX control as input, supply all three arguments. To set
`tag()` or populate the case-sensitive `params()` map before opening, create
a `DialogInfo` and call its instance method `showModal()`.

The window wraps its content in a styleable `modal-dialog-border` and calls
`windowInitialize()` followed by `itemToControls()` once. Both hooks start
on the JavaFX thread and can finish asynchronously. A failure closes the
window and completes the request exceptionally. The acceptance handler
explicitly calls `controlsToItem()` when needed. After it succeeds, set the
payload with `setResultData()` and call `setModalResult(ModalResult.Ok)` on
the JavaFX thread. Cancel also closes the window. None leaves it open.
Closing the window directly leaves the default outcome at None.

### Messages, input and progress

Open the basic dialogs on the JavaFX application thread. Supply a calling
control or window to select the owner explicitly.

```java
MessageBox.yesNo("Discard changes?", btnCancel).thenAccept(confirmed -> {
    if (confirmed) {
        discardChanges();
    }
});
```

Only Yes returns true. No has initial focus,
the arrow keys switch answers and Escape rejects the question. Use
`MessageBox.info()` or `MessageBox.error()` for a selectable message with a
Close button. The exception overload displays only the exception message.

`InputBox` accepts a nonblank string and trims surrounding whitespace.

```java
InputBox.showModal("Customer name", currentName, btnEdit).thenAccept(data -> {
    if (data.result()) {
        updateName(data.value());
    }
});
```

Cancellation preserves the initial
value. The `isNumeric()` hint does not enforce numeric validation.

`PleaseWaitDialog` is a non-modal progress window. Create it with an
optional message, call `initOwner()` if needed and then `show()`. Keep long
operations off the JavaFX thread. Update the message with `setMessage()`
and call `closeDialog()` on the JavaFX thread on both success and failure.
Normal window close requests, `close()` and `hide()` leave it open.

`Ui.inputBox()` delegates to `InputBox.showModal()`. Use `Ui.pleaseWait()`
to share one progress window. Repeated calls update the message and retain
the original owner. After `closeDialog()` the next call opens a new window.

Use `LoginDialog.showModal(data, caller)` with a `LoginBoxData` request.
Check `changeServerRequested()` before handling cancellation. On OK the
application authenticates the returned credentials and clears the password
after use. A null `cultureCode()` requests the user's profile language.

Use `FirstRunDialog.showModal()` for the initial God account and
`FirstRunDialog.showModal(caller, true)` for a standard user.
`ChangePasswordDialog.showModal(userName, caller)` requires the current
password. Pass `false` as the third argument for an administrative reset.
Check `result()` before passing accepted values to `AppUserAccounts`.
Both dialogs preserve password whitespace and reject blank passwords.

Use `RemoteConnectionSettings` to manage the Web API address in the
application folder. For these settings a relative `appFolderPath()` is
resolved under `SysConfig.configurationFolder()`. Absolute paths are unchanged.
`connectAsync` tries the selected or saved HTTPS address
and offers retry for connection failures and invalid JSON responses.
Caller cancellation stops retries. The host calls `remember` after confirming a connection.
Pass `owner -> settings.editAsync(owner, current)` as the last argument to
`ConfigDialog.showJsonModal` to edit the next sign-in address.

Use `DbConnectionEditDialog.showModal(info, caller)` to edit a connection.
Only OK updates the supplied object. Pass `false` as the third argument
to hide local connection testing. The preview masks passwords and extra
option values. `showInfo(name, provider, timeout, caller)` displays a
read-only summary without receiving the connection string.

`DatabaseWorkbenchForm` hosts `connectionExplorer()` and `interactiveSql()`.
The console follows the initial and subsequent selections in the explorer.
The form refuses close requests while a SQL batch is active.

Use `DbConnectionExplorerControl.setConnections` to display named connections
and their already loaded schemas. Call `reload()` after changing the assigned
list to rebuild the tree without querying the database. Connect and Refresh
load metadata in the background. A failed refresh keeps the last snapshot.
Disconnect unloads metadata. Register an SQL text listener with
`addSqlTextRequestedListener` to receive source code, field lists and SELECT
statements for tables and views. The explorer does not execute this text.

Enable connection changes individually through `DbConnectionExplorerOptions`.
For persistent changes pass `Db.connections().list()` to `setConnections`
and enable `persistConnectionChanges`. With `allowCreateDatabases` enabled,
adding a connection can prompt to create a missing database on supported
providers. Deleting a connection leaves the physical database intact.

Use `SqlConsoleControl.setConnection` to select or clear the active connection.
`showSqlText` focuses the editor without executing SQL or recording history.
The editor uses JavaFX 25's incubating rich text module internally. It shows
line numbers and defaults to `HighlightMode.SQL`. Use `setHighlightMode` to
change the coloring without changing execution. SQL and Markdown follow the
active theme. Other modes display plain text. `Highlighters.findByExtension`
recognizes extensions with or without a dot and returns `None` for unknown
extensions. Use `Highlighters.supports` to check for coloring rules.

The host can subscribe to log messages and close requests. F5 and `execute()`
run the editor contents sequentially with the initial connection settings.
Each SELECT gets a read-only, filterable result tab. Install
`setConfirmExecStatementAsync` to approve non-SELECT statements. Declining
skips that statement. An error stops the batch. Earlier committed changes
remain in effect. The log includes the executed SQL text.

`SqlConsoleHistory` keeps the exact editor text. Pass the connection's
`DbServerType` to `add` for provider-specific quoting. Separate independent
statements with semicolons. The final semicolon is optional. Line breaks
alone do not split queries. Procedural scripts with internal statement
delimiters and client directives such as GO or DELIMITER are outside this scope.

Use `TripousAboutDialog.showAsync(owner, name, description, Main.class)`
to show the application version from its package or module. The dialog
omits the version when release metadata is unavailable.

### Desktop logging and exception handling

When `Ui` initializes, it preserves an existing `Sys.uiLogProc()` callback.
Otherwise it routes UI messages to the attached log box or to standard error.

Install the optional services on the JavaFX application thread during startup.

```java
edtLog.setEditable(false);
LogBox.initialize(edtLog);
DesktopExceptionHandler.initialize();
```

Call `LogBox.append(text)` for raw text or `LogBox.appendLine(text)` for
timestamped messages from any thread. A queued `LogBox.clear()` preserves
writes made after the clear. The box keeps the most recent 200,000 characters
by default. Use `LogBox.setMaxLength(value)` to change the limit.
`Ui.debug()` writes only when `Sys.debugMode()` is enabled and uses standard
error when there is no log box.

`DesktopExceptionHandler` installs the JavaFX thread handler and the JVM
default uncaught exception handler. Threads with their own handlers can still
handle their errors independently. For a failed asynchronous operation that
the application does not handle locally, call
`DesktopExceptionHandler.observe(stage)`. The asynchronous overload of
`Ui.post()` already observes the returned stage.

`TripousDesktopException` extends `TripousRuntimeException`. It signals a
missing or incompatible form module, a second binding of an item context or
page, a second assignment of the page's data form, or repeated initialization
of a reference menu.

The error dialog shows only the message for a `TripousBusinessException`.
Other failures include the reporting thread and stack trace in debug mode.
After dismissal the message goes to the attached log box.

In `Application.stop()`, call `DesktopExceptionHandler.shutdown()` and
`LogBox.shutdown()` to restore the previous handlers and release the target.

### Showing desktop notifications

On the JavaFX application thread, call `Ui.infoNote(message)`,
`Ui.successNote(message)`, `Ui.warningNote(message)` or `Ui.errorNote(message)`.
Use `Ui.note(message, type)` when the application selects a `DesktopNoteType`
at runtime. Each method returns the displayed `DesktopNote`.

The newest note appears at the bottom right of the main window or, if
unavailable, the primary screen's working area. Notes close after 10 seconds
by default. Click a note to stop its timer and remove it from the automatic
stack. Drag its title to move it, resize it from the lower right, or select
and copy message text. Press Escape or click × to close it.

`Ui.settings()` supplies the size, duration (1–30 seconds) and colors for
new notes. Eight-digit colors use the C# `#AARRGGBB` format. Invalid colors
fall back to the defaults. Changing the theme preserves the note colors.

### Managing form tabs

Create one `AppFormPagerHandler` per JavaFX `TabPane` on the application thread.

```java
var workspace = new AppFormPagerHandler(pager);
workspace.setCanUserReorderTabs(true);
workspace.setTabHeaderContextMenuVisible(true);
workspace.setMaxAllowedTabPages(12);
var request = FormContext.create(AppForm.class, FormDisplayMode.TabItem)
        .setFormId("Tools").setTitle("Tools");
AppForm form = workspace.showAppForm(request);
CompletionStage<Void> ready = form.setup(form.context());
```

`showAppForm()` selects an existing form by case-insensitive ID before checking
the tab limit. The limit counts all tabs and defaults to -1 (unlimited).
Use `findTabItem()` or `findAppForm()` to look up an opening without selecting it.
Calling `setup()` with the returned form's own context retrieves its startup
stage without restarting it. Immediate failures propagate to the caller.
Later startup failures remove the tab and complete the stage exceptionally.

Use `workspace.showDataForm(name)` or `workspace.showDataForm(name, caller)`
for a tab that owns its local module. With `workspace.showDataForm(context)`,
the caller retains ownership of the source. User-initiated tab closure asks
before discarding unsaved data or editor input.

The handler uses the JavaFX `ALL_TABS` closing policy so middle-click works on
unselected tabs. Reordering and the header menu are optional. Menu actions
use the clicked header and current tab order, skip forms protected from
user closure and stop at the first veto. Earlier closures remain effective.
`workspace.closeForm("Tools")` requests programmatic closure even for a
protected tab. The form can still veto the request.

### Building a toolbar

Use `tripous.desktop.fx.ToolBar` on the JavaFX application thread. The helper
creates a native `javafx.scene.control.ToolBar` or accepts one in its constructor.
For example, in a form with a tree and a host-supplied list of commands:

```java
var bar = new tripous.desktop.fx.ToolBar();
bar.addButton("arrow_out.png", "Expand", () -> Ui.expandAll(tree, true));
bar.addSeparator();
bar.addRange(definitions, canExecute, execute);
setTop(bar.panel());
```

The host supplies `canExecute` and `execute` callbacks by command name.
Each button keeps its `CommandDef` in `getUserData()`. Toggle commands check
availability on every selection change, including programmatic changes.
The helper observes asynchronous failures through `DesktopExceptionHandler`.

Pass a predicate to `addDropDownButton()` to allow or cancel menu opening.
Hovering over a disabled button in the toolbar shows its tooltip. The
button stays disabled and keeps its original position and action handler.
Combo boxes follow an `ObservableList` directly and copy other iterables.
Use `placeControlBefore(pivot, item)` or `placeControlAfter(pivot, item)`
to reorder existing items. Switching panels clears the old panel.

### Building menus and registering form commands

Use `MenuExtensions` with a JavaFX `Menu` or a list of menu items, such as
the list returned by `ContextMenu.getItems()`. Use `addMenu()` for a submenu
and `addMenuItem()` for a leaf.

```java
var menu = new ContextMenu();
var view = MenuExtensions.addMenu(menu.getItems(), "View");
MenuExtensions.addMenuItem(view, "Expand", () -> Ui.expandAll(tree, true));
MenuExtensions.addSeparator(view);
MenuExtensions.addCheckBoxMenuItem(view, "Toolbar", bar.isVisible(),
        event -> bar.setVisible(((CheckMenuItem) event.getSource()).isSelected()));
```

An optional tag is available through `getUserData()`. Setting the initial
check state does not run the action.

`CommandRegistryExtensions.registerDataFormCommand()` takes a registry, a
`FormDef`, a title key, an image file name, a placement or set of placements,
and a synchronous handler. The form supplies the command name and security
level. The handler receives the command and user context and opens the form.
Use the returned `CommandDef` to build the toolbar or command tree.

### Building a typed tree

`TreeNode<T>` keeps the caption separate from the JavaFX tree item's value.
Use `TreeNodeCell<T>` to display the caption, icon, font weight and spacing.

```java
TreeNode<Integer> root = Ui.createContainerNode("Customers");
root.getChildren().add(Ui.createLeafNode("Northwind", 42));
root.setExpanded(true);
var tree = new TreeView<>(root);
tree.setCellFactory(view -> new TreeNodeCell<>());
```

In this example, the root has no value and the leaf's `getValue()` returns
the customer ID. Use `Ui.createTreeNode(caption, fontWeight, iconFile, value, spacing)`
for a custom presentation. Icon names use `JavaFxAssets.findImage16`.
Blank or missing names leave the caption visible without an icon.

### Displaying a command sidebar

Use a separate `AppFormPagerHandler` for the sidebar. Supply the definitions
and two callbacks from the host. For example, with a registered `edit`
command and the current `UserContext` in `user`, the host can open the tree as follows.

```java
var group = commands.createGroup("Sales", "Sales", CommandPlace.TreeView, user, edit);
var request = CommandTreeViewForm.createFormContext(List.of(group),
        name -> commands.canExecute(name, user),
        name -> commands.executeAsync(name, user));
sidebar.showAppForm(request);
```

The Commands tab stays open until the host closes it. Expand and Collapse
apply to all folders. Double-click a command or select it and press Execute.
Both actions check availability by name immediately before dispatch.
The host supplies the visible hierarchy and handles execution. The tree
does not wait for completion on the UI thread. Asynchronous failures reach
the JavaFX application thread's uncaught exception handler.

### Desktop grid column definitions

Use `GridColumnDef.from(col)` to describe a source column or
`GridColumnDef.from(col, field)` to include the field title, display and
edit formats, lookup source and read-only flag. Either the column or
the field can make the result read-only.

An empty display format uses `Types.getDefaultFormat`. Integer columns
use `0`. Date and date-time columns also use their default format for
editing. The descriptor stores alignment, sorting, grouping and aggregate
settings independently of JavaFX controls.

The JSON representation excludes the Java runtime type. After loading a
definition, use `setDataType(col.type())` to restore type information from
the source schema. The source null policy is available before that step.

### Read-only TableView binding

Use `GridBinder.bindGrid(grid, ds)` on the JavaFX application thread for
a read-only grid with generated columns. Supply a `SelectDef` and a
`TableDef` to apply SELECT labels, presentation flags and field metadata.
The grid uses its own column definitions. Captions, extended properties
and caller-supplied definitions stay unchanged.

```java
var amount = GridColumnDef.from(colAmount).setAlignment(HorizontalAlignment.Right)
        .setDisplayFormat("N2").setSortIndex(0).setSortDirection(ListSortDirection.Descending);
var columns = List.of(GridColumnDef.from(colName), amount);
var binder = GridBinder.bindGrid(grid, ds, select, table, columns, locale, false);
```

A nonempty list selects the fields to show. A negative `visibleIndex`
hides a column. Equal indices keep the specified order. With an empty
list, the grid follows schema order and respects hidden fields. Titles
use the explicit grid title, SELECT label, field title or source caption,
in that order. Headers are localized. Boolean values use the Tripous
`x` marker. Split date-time fields create separately sortable Date and
Time columns. The time column identifier ends in `_Time`.

Sorting uses typed values and affects every control sharing the view.
The default binding selects the first visible row after sorting. Pass
`false` for `goToFirst` to preserve the current row. The initial width
estimate measures the header and up to 200 visible rows, bounded to
56–480 pixels. Call `bestFitColumns()` to repeat it after a data change.
Call `close()` before reusing the grid. It removes the generated columns,
rows and listeners and leaves the data view open.

### List grid filters

Column filters are off by default. Use `DataForm.setListFilterPanelVisible(true)`
for a form's list grid or `binder.setFilterPanelVisible(true)` on a read-only
or editable list. Detail grids do not support this option. Locator popups
keep their separate setting. The translations form enables list filters.

Enter applies a substring, wildcard pattern (`*` or `%`) or comparison
such as `>=10`. Escape cancels the draft and Delete clears the column.
Right-click the caption to clear one or all filters. All active filters
must match. Filtering affects only the grid and preserves the source
view's row filter. Hiding a column clears its filter. Rebinding the list
starts with empty filters.

### Editable TableView binding

Use `GridBinder.bindEditableGrid` to generate writable columns for text,
numbers, Boolean flags, lookups, `LocalDate` and `LocalDateTime`. The same layout, SELECT metadata,
locale and selection options used by `bindGrid` are available.

```java
var binder = GridBinder.bindEditableGrid(grid, ds, select, table, columns, locale, false);
```

A read-only source column, computed expression, read-only grid definition,
or field marked `ReadOnly` or `ReadOnlyUI` prevents editing. The binder
also protects joined fields, snapshots and the detail relationship key.
Locators, images and memos remain display-only.

An explicit column lookup takes precedence over the field lookup. The
binder resolves names through `DataRegistry`. Pass a `Map<String, LookupSource>`
as the last argument to supply form-owned sources first. Choices are
loaded at binding time. Rebind to pick up a changed list. Columns display
and sort by label. Selecting a different item writes its typed key and
updates the edited row's snapshots. A null item clears both when allowed.
An unknown key remains visible until the user chooses a replacement.

For `LocalDateTime`, the default editor uses the combined edit pattern.
`DateOnly` writes midnight and `TimeOnly` uses January 1, 2000.
`SeparateDateAndTime` edits two parts of one value. Changing either
part preserves the other, using the same defaults when starting from
null. Clearing either part clears the whole nullable timestamp.

Press F2 or Enter to edit. Enter accepts the draft and keeps the cell
selected. Escape discards it. A click or Space toggles a
Boolean marker. Integral flags write zero or one in the original type.
Text-based editors use `editFormat` independently of `displayFormat`.
Leaving unchanged text preserves the exact stored value. Blank input
clears a nullable field. Required fields reject blank input. Invalid
drafts keep the editor focused for correction. Closing the binder
discards an open editor and restores the grid's previous editable state.

Before saving, call `binder.applyPendingEdits()` and stop if it returns
`false`. A successful call posts the active cell to its row. It does
not save the row to the database. Call `binder.cancelPendingEdits()` to
discard only the active draft. Earlier changes remain in the row.

Home and End select the first and last visible columns outside edit mode.

Tab and Shift+Tab move between editable cells across visible rows.
The search starts at the current cell, even when it is read-only. At
the outer boundaries, focus passes to the next or previous form control.
With an editor open, the first outward press commits a valid value and
stays on the cell. The next press leaves the grid.

Tripous in-place editors publish `GridCellEditEvent.VALIDATING` after
conversion and `GridCellEditEvent.COMMITTING` before the JavaFX column
writes the value. Register handlers on the grid. Call `reject(message)`
to stop the attempt and show a message. The editor keeps focus and the
draft until correction or Escape. This example checks an integer column.

```java
grid.addEventHandler(GridCellEditEvent.VALIDATING, event -> {
    if ("Qty".equals(event.column().getId()) && event.value() instanceof Integer qty && qty < 0) {
        event.reject(Texts.L("Quantity cannot be negative."));
    }
});
```

See the [grid navigation specification](tripous-desktop-fx/grid-navigation-spec.md)
for focus, selection and error handling.

## JavaFX field bindings

Use the `Binder.bind` overload for the control. Text fields and text areas apply edits when they lose focus. In a bound text area, Shift+Enter inserts a newline. Check boxes update boolean columns when toggled.

A `DatePicker` binds to a `LocalDate` column. Select a date from the calendar or type it and leave the field. Partial dates follow the Tripous date-entry rules and the locale's short date order. For example, with day-month-year order, `26` means January 26 of the current year, and `2030-03` means March 1, 2030. An empty editor clears the date on commit.

Press Escape in a text, numeric, or date editor to discard uncommitted input and restore the value displayed before the edit.

Use `Binder.bindNumber` for `BigDecimal`, `Integer`, or `Long` fields. The editor uses the application locale supplied to the binder and accepts numbers without digit grouping. Focus loss applies the edit. Blank input clears the value, and invalid input restores the last displayed value. The customer form demonstrates this with **Credit limit** and **Payment days**.

For a list-only `ComboBox<DataRow>` or a single-selection `ListView<DataRow>`, supply a second data source for the choices, a value column, and a string display column. The control displays the label and writes the selected key to the edited row.

```java
Binding countryBinding = Binder.bind(cboCountry, dsCustomers, colCountryId,
        dsCountries, colId, colCountryName);
```

Filtering out the selected choice clears its visible selection and preserves the stored key. Call `close()` on each binding when the form closes.

Bind a `TableView<DataRow>` with `Binder.bind(grid, ds, autoCreateColumns)`. Use `true` for generated display columns based on the table schema, or `false` to keep the grid columns and editors configured by the form. Both modes synchronize visible rows, selection, and sorting with the data source.

Click **Delete selected customer** to remove the current customer from the in-memory table. The first remaining visible row becomes selected.

Click **Revert changes** to undo edits and deletions since the last baseline. Click **Accept changes** to make the current contents the new baseline for this session. Both actions operate in memory.

### Grouping fields with ItemBinder

Create one `ItemBinder` per `DataView` on the JavaFX application thread. The field overloads use the same controls and columns as `Binder`, with the edited view supplied once to the constructor. Keep the binder for the lifetime of the form.

```java
var binder = new ItemBinder(dsCustomers);
binder.bind(edtName, colName);
binder.bindNumber(edtLimit, colLimit, locale);
binder.bind(picker, colDate);
```

Before saving, stop if `binder.applyPendingEdits()` returns false. Invalid numbers and dates remain visible for correction even after focus moves to Save. Earlier valid edits remain in the row. Calling `refresh()` explicitly discards pending text and reloads the controls from `currentRow()`. Ordinary row changes and field updates are automatic.

Closing an individual binding removes it from the read-only `bindings()` view. Use `clear()` to disconnect all fields for reuse with the same view. Call `close()` when the form closes and create a new binder when switching views. The form retains ownership of the data source.

`binder.fieldBindings()` exposes the same entries as `FieldBinding<?>` objects.
Use `fieldName()`, `control()` and `lookupSource()` to customize an editor.
Call `binding.refresh()` to reload just that field. To replace a lookup's
choices and selection without writing to the row, wrap both operations in
`binding.runRefreshing(() -> { ... })` on the JavaFX thread. The guard covers
only synchronous changes through that binding. Nested calls restore the
previous `isRefreshing()` value even when an exception propagates.

A standalone `LocatorBox` uses `setLocatorDef(definition)` and searches when
the user ends a search field with `?`. A single match is selected immediately.
For multiple matches, use Enter or double-click to select and Escape to cancel.
Use `setTargetBoxValue` and `refreshTargetBoxes` for display without searching.
A provider supplied through `setRemoteSearchAsync` transfers ownership of its
table result to the box. Read the selected row inside the synchronous
`addRowSelectedListener` callback. Close the box when releasing the form.

Use `binder.bind(box, field)` for a registered locator. `ItemPage` creates this
binding automatically. Selection writes the reference key and mapped fields
to the original work row. The box follows the current row and its mapped
values, including snapshot changes that leave the key unchanged.

Connect `page.context()` with `setModule(module)` or `bindDataSource(definition, source)`,
then call `page.bind()` or `page.bind(columnCount)` once. Call `applyPendingEdits()`
before saving or locking the page and stop if validation fails. `setReadOnly(false)`
restores field and grid restrictions. Call `refresh()` after changing modes.
Override `isInsertMode()` for sources without a local module. Close the page
when the form is released.

Use `bindDataSource(definition, source, finder)` to supply an
`IRegistryItemFinder` for one opening. The primary and one-to-one item
binders resolve lookup and locator definitions through that finder.
The default finder reads `DesktopRegistry` and `DataRegistry`.
For an independent session, pass `DesktopRegistryPacket.exportLocalJson()`
or a server packet to `DesktopSessionRegistry.loadJson(text)`. Supply the
returned finder to `DataFormContext.createWithDataSource`. The loader
preserves class names and resolves form modules within the packet.
`detailReferences()` returns the source when it implements
`IDetailReferenceSource`, or null otherwise. Master, one-to-one and detail
editors use the provider's preloaded choices per field and delegate locator
searches to it. Return a loaded lookup source from `reloadLookupAsync()`.
The page applies it on the JavaFX thread only while the original editor,
work row, key and edit permissions are still current.

The context's `topTableUiInfo()` lists visible
one-to-one tables and detail grids separately. Closing the context releases
the main binder and all binders created by `createOneToOneBinder()`. The
caller retains the module and its work views.

`ItemPage` supplies the context's editor callback. Override `createEditor`
to customize ordinary fields. `UiFactory` provides field labels, large memo
editors and display-only images from byte arrays or local paths.

`UiItemPage` groups bindable fields in definition order and opens General
by default. Each group fits one to three columns using `formColumnWidth()`
and the requested column count. Fields flow down each column before moving
right. Resizing keeps the same editors and pending input. Large memos
appear in their own collapsed groups.

Automatic one-to-one editors follow the master fields and cover only direct
children of the top table. One-to-many sections nest recursively. A single
detail has a caption. Siblings use tabs ordered by `ModuleDef.detailOrder()`.
Each detail grid edits its table's existing work view. The generated columns
follow field declaration order and omit the master link, hidden fields,
memos and images. The item context releases the grid bindings on close.

A detail locator projects its visible mapped fields as separate columns.
Typing a term followed by `?` searches the corresponding source field.
Selecting a match updates the key and mapped values on the original work
row, even when changing the key filters that row out of view.
An unchanged editor follows normal grid navigation. Pending searches,
unselected text and rejected selections block navigation and
`applyPendingEdits()`. Escape dismisses the result popup first. In the
editor, Escape discards the search and restores the stored display.

Enable `Ui.settings().setShowLocatorGridFilterPanel(true)` to filter detail
locator results locally. Each column accepts a substring, a wildcard pattern
(`*` or `%`) or a comparison such as `>=10`. All active filters must match.
In a filter, Enter applies, Escape cancels the draft and Delete clears that
column. Filtering keeps the selected row if it remains visible. Otherwise,
select a row before pressing Enter, even if only one match remains.
Without a selection, Enter leaves the popup open. Escape dismisses it.
Standalone locators keep their usual layout.

Right-click a lookup or use the locator's `...` button in a form or active
detail editor. Reload updates lookup choices without changing stored keys
or snapshots. Clear removes the reference and mapped values when allowed.
Set `ItemPage.setFormDef()` before binding to supply a registered custom
menu class. Custom hosts can use `FormDef.createReferenceContextMenu()`
and `initialize(host, binding)`. Check `command.isCurrent()` on the JavaFX
thread before applying a delayed result. In a `DataForm`, Show List, Edit
and Add open the referenced form. Locator View opens it read-only and
leaves the key unchanged. Remote forms use the opening context's
`referenceDataSourceFactory`. The caller owns supplied sources. The page
checks the editor again after each wait and applies the accepted key only
after any required lookup reload succeeds.

Override `executeReferenceShowList`, `executeReferenceReload`,
`executeReferenceView`, `executeReferenceEdit`, `executeReferenceAdd` or
`executeReferenceClear` on `ItemPage` to customize one action. Each receives
the original `ReferenceMenuCommandContext`. Return the completion stage so
the menu stays busy until the action finishes. The standard implementations
check the captured action and call `canExecute` even when invoked directly.

Each generated detail section places a compact toolbar above its table.
The buttons and Shift+Insert / Shift+Delete share the page's grid commands.
Add uses the current parent and Delete asks for confirmation before removing
the selected work row. Override `ItemPage.getGridCommands()` to customize
the actions and `canExecute()` to restrict their availability.
A hosting form can veto a command for a particular table by overriding
`DataForm.canExecuteGridCommand(context)`. Call `updateUi()` after changing
the policy. Hosted grids require an editable item in Insert or Edit.
Excluding Insert or Delete also excludes the corresponding Add or Delete
command from the generated detail toolbar.

After layout, use `page.getDetailInfo("OrderLines").toolBar()` to add controls
to one detail, even when it has no standard commands. The toolbar appears
with its first control and hides when empty. Use `findDetailInfo(name)` for
optional details. It returns null if the table is absent.

### Applying field definitions

Pass a `FieldDef` as the last argument to any `ItemBinder` field overload. The binder reads the metadata at binding time. Rebind the field after changing its definition.

```java
binder.bind(edtName, colName, fieldName);
binder.bindNumber(edtLimit, colLimit, locale, fieldLimit);
binder.bind(chActive, colActive, fieldActive);
```

- A read-only or computed column, `ReadOnly`, or `ReadOnlyUI` prevents edits. Text controls remain selectable. Other editors are disabled. The form controls the editing mode for `ReadOnlyEdit`.
- Both the column and the field must allow null and the field must have no `Required` flag. With a definition, blank text becomes null. A required editor rejects blank input and a required lookup restores its selection. Save checks required values even if the editor was initially empty.
- Integral check boxes require `field.isBoolean()` or `col.isCheckBox()`. Null and zero display as unchecked. All other integers display as checked. Toggling writes zero or one in the column's type.
- Numeric and date editors switch between `displayFormat` and `editFormat` on focus changes. Formatting alone never writes the rounded value back. Numbers support Java decimal patterns and the standard N, F and D forms (for example `N2`, `F3` and `D4`). Dates use Java date patterns such as `dd.MM.yyyy` and retain Tripous partial date input. Without an explicit numeric edit pattern, the editor shows the full precision without grouping.

### Simple choices and images

Use a list of values when the selected item itself belongs in the column. Both controls copy the list at binding time. Rebind to replace the choices. A value missing from the list leaves the selection empty and stays in the row.

```java
binder.bind(cboColor, colColor, List.of("Red", "Blue"));
binder.bind(lboRank, colRank, List.of(10, 20, 30), fieldRank);
binder.bindImage(photo, colPhoto);
```

`bindImage` displays a `byte[]` or a local file path stored in a string column. The form controls the size and aspect ratio of the `ImageView`. Missing or unreadable images clear the view. Call `binder.refresh()` to reload a file after its contents change. Images never post edits or participate in required input checks.

### Binding a LookupSource

Use a `ComboBox<LookupItem>` when a field stores a key and displays a label. For a registered lookup, pass the field with its `lookupSource` name or supply the name explicitly. Each named binding creates its own source.

```java
binder.bindLookup(cboCountry, colCountryId, fieldCountry);
binder.bindLookup(cboCurrency, colCurrencyId, "Currencies");
```

You can also pass a `LookupSource` as the third argument and an optional `FieldDef` as the fourth. Binding loads the list synchronously and can throw `SQLException`. To avoid database work on the JavaFX thread, load the source before handing it to the form. After replacing the contents of a form-owned source, call `binder.refresh()` to update the choices. Closing the binding leaves the source intact.

User selections update the key and any snapshots mapped in the field's table definition. Snapshot matching uses the direct join alias, then the lookup table name or the lookup definition name. Clearing an optional selection clears its mapped snapshots. Changing rows or refreshing the editor preserves stored keys and snapshots, including keys missing from the list. Integral keys must fit the column type exactly.

### Editing date-time fields

For a `LocalDateTime` column, choose the overload of `ItemBinder.bindDateTime` that matches the field's `DateTimeDisplayMode`.

| Mode | Editors | Behavior on edit |
| --- | --- | --- |
| Default | `TextField` | Parses the field edit pattern or the application date-time pattern. |
| DateOnly | `DatePicker` | Stores the new date at midnight. |
| TimeOnly | `TextField` | Stores the new time on 2000-01-01. |
| SeparateDateAndTime | `DatePicker` and `TextField` | Combines both parts into one value. Changing only the date preserves the complete time. |

```java
binder.bindDateTime(edtCreated, colCreated);
binder.bindDateTime(edtStart, colStart, fieldStart);
binder.bindDateTime(pickerDue, colDue, fieldDue);
binder.bindDateTime(pickerMeeting, edtTime, colMeeting, fieldMeeting);
```

Time editors display `HH:mm` and accept `HH:mm` or `HH:mm:ss`. Unchanged values retain hidden precision. Invalid input prevents saving and navigation. When starting from null, enter both parts of a split value before leaving the row. Clearing either part of an existing nullable value clears the whole value. For a `LocalDate` column use `bind(picker, colDate, field)` with Default or DateOnly.

## JavaFX integration tests

From a graphical desktop session, run `mvn -Pjavafx-integration verify` to run
the standard tests and JavaFX workflows. The Customer Demo test checks
customer and contact insertion, posting on focus loss, and reverting changes.
A second window checks that editing a quantity and reverting the edit update
the calculated total in both a bound text field and a visible grid cell.
The ItemBinder tests cover grouped edits, focus changes before Save and listener cleanup.
The standard `mvn verify` does not require a display.

For the desktop test suite on Linux without a graphical session, run
`bash Scripts/test-javafx-xvfb.sh`. The script starts Xvfb and Metacity
in a private D-Bus session so that editor focus and popup windows work.
It requires `xvfb-run`, `Xvfb`, `xauth`, `xprop`, `dbus-run-session` and
`metacity` on PATH. Additional arguments are passed to Maven.

## Data module and select view integration tests

`AppUserAccountsTest.managesAccounts`, `SysAppUserDataModuleTest.updatesProfiles`,
`DbLogListenerTest.deliversEntries`, `SysLogDataModuleTest.writesAndReadsLog`,
`SystemDefsTest.runsSystemModules`,
`LocatorTest.executesLocator`, `SelectViewTest.executesView`, `SelectViewTest.filtersIntegerBooleans`,
`DataModuleSchemaTest.completesAndLoadsStocks`,
`DataModuleListTest.selectsAndSavesList`,
`DataModuleItemTest.loadsAndDeletesTree`, `DataModuleDeleteTest.deletesByVersion`,
`DataModuleCommitTest.commitsTree`, `CodeProviderCommitTest.reservesCodes`
and `DataModuleBatchTest.postsGroups` always run on SQLite.
To exercise an external provider, set a dedicated writable test connection
using `TRIPOUS_TEST_<PROVIDER>_MODULE_CONNECTION_STRING`, where the provider
is `POSTGRESQL`, `MYSQL`, `FIREBIRD`, `MSSQL` or `ORACLE`. Each test creates
and drops its own uniquely named tables. The schema test checks inferred
fields and both stock query forms. The list test checks parameter binding,
filtering, sorting, row limits, cancellation and saving an update. The
item test creates three linked tables, loads and cancels edits on a selected
branch, then deletes one tree and verifies the other survives. The commit
test saves three levels with UUID and integer keys, checks rollback and
retry, reloads the tree and detects a stale version in a second session.
The Oracle fixture also creates and drops a sequence for each integer
key table and requires the CREATE SEQUENCE privilege. The numbering test
uses a private series table to verify rollback, monthly reset, manual codes,
inactive series and concurrent reservations. The batch test fails a detail
in the second group, verifies the first group's rows and counter, then
imports manual and generated codes from a separate table. Use an isolated
test database. Read-only connection variables do not enable these tests.

## PostgreSQL integration tests

Set `TRIPOUS_TEST_POSTGRESQL_CONNECTION_STRING` to a Tripous connection string
for an existing test database to run a read-only `SELECT 1` during `mvn verify`.

For the creation, sequence and table alteration tests, set
`TRIPOUS_TEST_POSTGRESQL_NEW_DATABASE_CONNECTION_STRING` separately. Use a disposable
server, a database name that does not exist and a role allowed to create databases
through the `postgres` maintenance database. The test leaves the new database
on that server. Both tests are skipped when their respective variable is absent.

## Firebird integration tests

Use Firebird 4 or later with the default `ReadConsistency = 1` for the
statement-level consistency expected by Tripous at `ReadCommitted`.
Set `TRIPOUS_TEST_FIREBIRD_CONNECTION_STRING` to an existing test database
for a read-only scalar check.

Set `TRIPOUS_TEST_FIREBIRD_NEW_DATABASE_CONNECTION_STRING` separately to test
creation and table alterations on a disposable server. Supply a new server-side path, a user with
creation privileges and `Charset=UTF8`. The test leaves the database on the server.
Each test is skipped when its variable is absent.

Normal connections disable Jaybird automatic creation. Only `createDatabase()`
enables it after a file-open error. Creation uses a 32 KiB page size, forced
writes and no overwrite. If another client creates the database between the
initial probe and Jaybird's own connection attempt, Jaybird can attach to that
database and Tripous can report success to both clients.

## MySQL integration tests

Set `TRIPOUS_TEST_MYSQL_CONNECTION_STRING` to an existing test database
for a read-only scalar check. For creation and data tests, set
`TRIPOUS_TEST_MYSQL_NEW_DATABASE_CONNECTION_STRING` separately to a fresh
database name on a disposable MySQL server with a user allowed to create
databases. The test leaves the database on the server. Each test is skipped
when its variable is absent.

Tripous disables Connector/J automatic creation and creates databases explicitly
with `utf8mb4`. Tripous maps `Charset=utf8mb4` to `UTF-8` for Connector/J without changing the saved connection string.
By default, `TINYINT(1)` loads as an integer. Specify
`tinyInt1isBit=true` to request Boolean values. Unsigned `INT` and `BIGINT`
load as `Long` and `BigInteger` respectively. Generated key methods use signed
Java `long` values. MySQL resets the AUTO_INCREMENT counter on a separate
connection because ALTER TABLE commits implicitly.

## SQL Server integration tests

Set `TRIPOUS_TEST_MSSQL_CONNECTION_STRING` to an existing test database
for a read-only scalar check and a filtered SELECT with an aliased sort key.
Set `TRIPOUS_TEST_MSSQL_NEW_DATABASE_CONNECTION_STRING`
separately to a new catalog name on a disposable server. The second test requires
access to `master` and permission to create a database. It leaves the new
database on the server. Each test is skipped when its variable is absent.

`insertAndGetId()` reads `SCOPE_IDENTITY()` in the INSERT batch so that a trigger
can generate its own identity without changing the returned key.
`setTableGeneratorTo()` passes its value directly to `DBCC CHECKIDENT`.
A new or truncated table uses that value for its first row. A populated table
or one emptied by DELETE uses the value plus the identity increment.

## Oracle integration tests

Use an existing Oracle service with the Thin driver. Set
`TRIPOUS_TEST_ORACLE_CONNECTION_STRING` for the read-only scalar test.
Set `TRIPOUS_TEST_ORACLE_SCHEMA_CONNECTION_STRING` separately for the write tests.
Use a dedicated disposable schema with a tablespace quota and permission to
create sessions, tables, sequences and views. The tests use unique object names
and drop those objects after use. Each test is skipped if its variable is absent.

Tripous uses Oracle sequences for integer keys. For a table named `Customer`,
`nextId()` reads `G_CUSTOMER.NEXTVAL`. Rolling back the transaction does not
reclaim the number. Sequence creation and restart use separate connections.
`setTableGeneratorTo()` leaves a missing sequence alone. Database creation is
outside the Oracle provider's scope.

For new DataTable columns, Oracle NUMBER with scale zero and precision 1–9 maps
to Integer, precision 10–19 to Long, and other NUMBER declarations to BigDecimal.
Integer conversions are exact and reject overflow. Oracle DATE and TIMESTAMP
retain the time of day. Text and binary LOB values are materialized before the
JDBC result set closes.
