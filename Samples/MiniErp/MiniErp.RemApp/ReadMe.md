# MiniErp.RemApp

This Maven module is the foundation for the remote JavaFX client of MiniErp.WebApi. It uses MiniErp.Common for business contracts and MiniErp.Desktop.Common for shared layouts. The local business modules in MiniErp.Lib stay on the server.

Build the module from the repository root with JDK 25.

```bash
mvn -pl :minierp-remapp -am package
```

The application launcher is not yet implemented.
