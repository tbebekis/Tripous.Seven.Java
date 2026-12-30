# Tripous Web

`tripous-web` is a Java 25 library for Spring MVC hosts. The Java module `tripous.web` requires `tripous.remoteops` transitively. Spring MVC and the JTE runtime are provided by the host. The library has no application entry point or JavaFX dependency.

## MVC views

Import `WebViewAttributes` in the host's Spring configuration to make `contextPath` available in MVC models. Its value is empty for a root deployment and `/minicrm` for an application mounted at that path. Prefix application URLs with this value once. A template served under `/minicrm/` can then resolve the script at `/minicrm/_content/TripousJS/js/tp.js`.

The [test host](../Tests/tripous-web-tests/) owns Spring Boot MVC, the JTE starter and the `io.github.tbebekis:tripous-js` resource JAR. The JTE Maven plugin generates Java sources from [home.jte](../Tests/tripous-web-tests/src/main/jte/home.jte) before compilation. Spring uses the compiled template at runtime. The host supplies a Tripous `StartupInfo` model without opening a database.

## HTML fragments

Import `JteViewToStringConverter` alongside `WebViewAttributes`. The converter uses the host's HTML template engine. It is the primary `IViewToStringConverter` because each `WebController` also implements that interface. Pass the injected converter to the base constructor as in [FragmentController](../Tests/tripous-web-tests/src/main/java/tripous/webtests/FragmentController.java).

Call `viewToString("partials/startup", info)` to return a fragment as a string. The optional third argument supplies named JTE parameters such as `Map.of("caption", caption)`. The renderer reserves `model` for the supplied object and `contextPath` for the current servlet context or an empty string outside a request. Each render has its own output and parameter map. Use application-defined template names relative to the template root, with or without the `.jte` suffix.

## Toolbar images

Import `TripousImageEndpoints` to serve the core library's light and dark icons at `/images/toolbar/find.png` and `/images/toolbar/dark/find.png` relative to the application context. File names are case-sensitive. Missing images return 404. Each PNG carries a SHA-256 ETag and requires revalidation. A matching `If-None-Match` returns 304 without a body.

## WebDesk definitions

Register forms and commands in `WebDeskRegistry` during application startup. Names are case-insensitive and retain their original spelling. A standard `WebFormDef` uses its name as the module name, `WebDataForm` as the view and `WebItemPage` as the item view. A custom form can omit the module and item view. Supply its view explicitly or register a provider before validating the form.

After registering modules, call `WebDeskRegistry.forms().checkDescriptors()`. Register explicit commands before calling `WebDeskRegistry.addFormCommands()`. This adds an asynchronous tree command for each form without an existing target, preserving the form's display mode, group, title key and required user level. Finish with `WebDeskRegistry.checkCommands()` to detect missing form targets.

The form's `canAccess` checks its own security level. Applications must also check module access when opening a data form.

## WebForm providers

After checking access, pass the form, the current request's converter and the user context to `WebFormProviderContext`. Call `WebFormProviders.execute(context)` to obtain a new `WebFormProviderPacket`. The standard provider renders the configured view with the form as its model.

For a custom form, annotate a provider class with `@WebFormProviderAttribute("Dashboard")` and register an instance with `WebFormProviders.register` at startup. Registration is explicit, case-insensitive and rejects duplicates. Registered providers are shared across requests. Keep request data in the context and local variables. A host can also execute a provider directly to pass additional view data for a standalone form.

The packet includes HTML, ordered stylesheets and scripts, and select and filter metadata from the local module. Remote hosts can append selects from their session metadata when no local module exists. See [WebFormProviderTest](../Tests/tripous-web-tests/src/test/java/tripous/webtests/WebFormProviderTest.java) for both paths and the JSON property names used by TripousJS.

## Ajax operations

Create one `AjaxOperations` registry per application. Mark each concrete `AjaxOperation` with `@AjaxOperationAttribute("App.Read")` and register its class explicitly at startup. Repeat the annotation for additional names on the same class. Names are case-insensitive. A blank or duplicate name rejects the entire registration.

The default registry uses a public no-argument constructor. For constructor injection, pass a factory that creates a fresh instance per call, for example `new AjaxOperations(applicationContext.getAutowireCapableBeanFactory()::createBean)`. The registry keeps the factory and invokes it only when dispatching a known operation.

Call `execute(request, context)` with a `RemoteRequest` and an `AjaxOperationContext` containing the controller and user context. Unknown names return `null`. Operation exceptions propagate to the caller. The protected `getStringParam` helper preserves string whitespace and returns `null` for missing or non-string values. See [AjaxOperationsTest](../Tests/tripous-web-tests/src/test/java/tripous/webtests/AjaxOperationsTest.java) for registration, injection and dispatch examples.

### Standard workspace operations

Call `registerStandard()` on the application's `AjaxOperations` instance during startup to enable the built-in handlers. Registration checks the entire batch before adding any names. A host that supplies its own remote workspace handlers can omit this call.

| Operation | Result |
| --- | --- |
| `App.GetCommands` | `Commands` in navigation order, filtered by command, form and module permissions. `PlaceIn` is a numeric mask and `DisplayMode` is an enum name. |
| `App.GetWebForms` | `WebForms` containing the name, title and group of each accessible form. |
| `App.GetWebForm` | `Form` containing the provider packet for `Params.WebFormName`, including the rendered HTML. |

Unknown and inaccessible forms both return HTTP 403 when requested directly. In the test workspace, the demo user can open `Dashboard`. The `Settings` form requires administrator access.

### Data module operations

Call `RemOp.initialize()` during local host startup to register the underlying RemoteOps handlers. The application's `registerStandard()` exposes seven WebDesk operations under `DataModule.*`. The server checks the current user's access to `ModuleName` and to a matching registered form before dispatch.

| Operations | Required form access |
| --- | --- |
| `Initialize`, `SelectList`, `Edit`, `GetFactBoxes` | Read access. `Edit` loads an existing item. |
| `Insert`, `Commit`, `Delete` | Write access. The matching form must allow changes. |

When `WebFormName` is supplied, that specific form must qualify. When it is absent or blank, any qualifying form for the module suffices. A read-only view therefore does not restrict writes through another accessible editor for the same module. `DataModule.GetRowDefaults` is not registered for Ajax.

### Lookup and Locator

`Lookup.GetList` accepts a `LookupName`. WebDesk finds the first matching field in an accessible form's module, including detail tables. It replaces the request's module, table and reference field with the registered names before calling RemoteOps. A lookup without an accessible reference returns HTTP 403.

`Locator.GetInfo` and `Locator.Execute` require access to the source module and at least one of its forms. For `GetInfo`, WebDesk resolves the destination module to its first accessible form in registration order. Both `Locator.Form` and `Locator.WebForm` contain that form name or an empty string when no destination is available. The shared locator definition stays unchanged. RemoteOps supplies the field mapping in `MapPlan` and executes the search.

## WebDesk Ajax endpoint

Extend `WebDeskAjaxController` in a concrete MVC controller and implement `getUserContext()` using the host's authenticated session. Pass the renderer and the application's `AjaxOperations` to the base constructor. The host must protect `POST /Ajax/Execute` with authentication and CSRF validation. The library does not install a security filter chain.

The [test host security configuration](../Tests/tripous-web-tests/src/main/java/tripous/webtests/TestSecurity.java) uses Spring Security form login and a session token. After login the [workspace template](../Tests/tripous-web-tests/src/main/jte/workspace.jte) sets the context-relative Ajax URL and sends the token in the `RequestVerificationToken` header. The logout form submits the same token as `__RequestVerificationToken`.

The controller accepts a JSON request, replaces missing or invalid IDs with UUIDs and sets the client type to `Web`. A successful operation returns `IsSuccess` and `Packet`. A failed operation returns HTTP 200 with `IsSuccess` set to false and a generic `ErrorText`. The test host uses 400 for malformed requests, 401 for anonymous Ajax calls, 403 for denied access or invalid tokens on signed-in requests, and 404 for unknown operations.

## Verify and run

From the repository root, run

```bash
mvn -pl :tripous-web-tests -am clean verify
java -jar Tests/tripous-web-tests/target/tripous-web-tests-0.1.0-SNAPSHOT.jar --server.port=8080 --server.servlet.context-path=/minicrm
```

Open [the test page](http://127.0.0.1:8080/minicrm/) and choose **Show TripousJS version**. The dialog displays the version loaded by the browser. Stop the host with Ctrl+C. Omit the context path option to serve the page at the root.

Open [the fragment](http://127.0.0.1:8080/minicrm/fragment?caption=Hello) to see a toolbar icon and a custom caption.

Open [the test workspace](http://127.0.0.1:8080/minicrm/workspace) and sign in with username `demo` and password `demo`. Choose **Send message** to call `Test.Echo` through TripousJS, then **Sign out**. This account exists only in the loopback test host.

Add `--tripous.test.data=true` to the launch command to enable an isolated SQLite database with the `Customer` module, read-only `CustomerView` and writable `CustomerEdit`. The host deletes the file on normal shutdown. [DataModuleAjaxTest](../Tests/tripous-web-tests/src/test/java/tripous/webtests/DataModuleAjaxTest.java) exercises the seven operations through authenticated HTTP requests.

The same database supplies the `Cities` lookup and `CitySearch` locator for `Customer.CityId`. The demo user can open `CityBrowse`, while an administrator resolves to `CityAdmin`. [ReferenceAjaxTest](../Tests/tripous-web-tests/src/test/java/tripous/webtests/ReferenceAjaxTest.java) covers both roles and the search results.

The automated tests use random loopback ports for both deployments. They check the rendered model, partial views, escaping of request text, both icon palettes, conditional requests, stylesheet and script links, and the bytes of all 44 TripousJS resources. They also check that the source template and missing resources are unavailable over HTTP.
