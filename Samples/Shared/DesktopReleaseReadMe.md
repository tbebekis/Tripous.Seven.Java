# @APP@ desktop demo for Linux x64

Extract the entire archive with `tar -xzf <archive>`. Open the extracted
`@APP@.App` folder and run `./bin/@APP@.App`. Keep `bin/desktop-demo.json`
beside the launcher. The package includes Java, JavaFX and SQLite.
Use a graphical Linux x64 desktop with GTK 3 and X11 or XWayland.

On first launch the demo installs sample records. Sign in as **admin**
with the initial password **tripous**. Change it under **General → Change Password**.
This account has full administrator access. Use sample data only.

The database is `@DATABASE@` in `$XDG_CONFIG_HOME/Tripous.@APP@.Java.Demo/`
or `~/.config/Tripous.@APP@.Java.Demo/` by default. Close the application
before backing up this folder. To update, extract the new package into a
new directory. The demo keeps your data and password in the same user folder.
