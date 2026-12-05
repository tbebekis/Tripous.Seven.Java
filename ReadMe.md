# Tripous.Seven for Java

Tripous.Seven is a library in development for data entry and business applications. The Java implementation draws on C# Tripous.Seven and TripousJS and is intended to accompany a book on the architecture of these applications.

The first milestone is an in-memory table model and a JavaFX demo in which a grid and editing fields share the current record through a `DataSource`.

The project uses JDK 25, Maven, and JavaFX.

## Run the demo

With JDK 25, run these commands from the project directory.

```sh
mvn install
mvn -pl tripous-desktop-demo javafx:run
```

In IntelliJ IDEA, open the root `pom.xml` as a Maven project and select **Customer Demo** from the Run/Debug configurations. This configuration starts `CustomerDemoLauncher` and enables native access for the `javafx.graphics` module.

Select a customer, edit the name in the text field, and press Enter. You can also edit the name by double-clicking its cell in the grid. Click the **Name** column header to sort. If editing a name changes its position in the sorted grid, the same record remains selected.

The **Filter by name** field filters the grid as you type. The current record stays selected while it remains visible. If the filter hides it, the first visible row becomes selected. When there are no matches, the fields are cleared.

Click **Delete selected customer** to remove the current customer from the in-memory table. The first remaining visible row becomes selected.

Click **Revert changes** to undo edits and deletions since the last baseline. Click **Accept changes** to make the current contents the new baseline for this session. Both actions operate in memory.
