# Grid Navigation Specification

A bound JavaFX `TableView` uses cell selection. Both manually configured and
automatically generated columns participate in navigation. Hidden columns are
skipped. Read-only cells can be selected and receive keyboard focus, and they
stay out of edit mode. Automatically generated columns are read-only.

## Starting an edit

- `Enter`, `F2`, and printable input open the focused cell's in-place editor
  when the grid, column, and cell allow editing.
- The Tripous text editor selects its entire existing value on entry.
- Printable input that opens an editor is consumed. The existing text remains
  selected until the user types again.

## Navigating and finishing an edit

| Key | Outside edit mode | In the Tripous text editor |
| --- | --- | --- |
| `Tab` / `Shift+Tab` | Select the next or previous visible cell in the row, including read-only cells | Commit the draft, then move in the same direction |
| `Left` / `Right` | Move within the current row | Move the text caret |
| `Up` / `Down` | Move between rows and keep the column | Use the editor's native handling |
| `Enter` | Open the editor if allowed | Commit and keep the edited cell selected |
| `Escape` | Use the grid's normal handling | Discard the draft and keep the edited cell selected |

Arrow navigation establishes a current cell if none exists. Horizontal
navigation stops at the first and last visible columns, and vertical navigation
stops at the first and last rows. Tab stays in the grid at both ends of a row.

When a commit reorders the view, selection follows the edited row by identity.
If filtering removes that row, selection follows the data source's current row.

## Responsibilities

- `GridBinding` synchronizes the data source and the grid. It can generate
  columns from the schema or use the columns configured by the caller.
- `GridEditController` handles keyboard navigation and uses JavaFX's
  `editingCell` to determine whether an edit is active.
- `Binder.TextCell()` supplies the in-place text editor for a manually
  configured editable column. The column's edit-commit handler writes the
  accepted value to the data row.

## Lookup cells

A manually configured column can use `Binder.LookupCell` with a lookup data
source, a key column, and a label column. The cell displays the label of the
stored key. If the lookup table has no matching row, the cell displays the key.

Entering edit mode opens the dropdown with the stored key selected when it is
among the available choices. The dropdown takes its choices from the lookup
source's visible rows at the start of each edit. Up and Down move within the
dropdown. Selecting an option stages its key until Enter or Tab confirms it.
Enter keeps the cell selected, Tab and Shift+Tab commit before navigating, and
Escape discards the pending selection.
