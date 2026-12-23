# Grid Navigation Specification

A bound JavaFX `TableView` uses cell selection. Both manually configured and
automatically generated columns participate in navigation. Hidden columns are
skipped. Read-only cells can be selected and receive keyboard focus, and they
stay out of edit mode. Only `GridBinder.bindEditableGrid` generates writable columns.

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
| `Home` / `End` | Select the first or last visible column | Use the editor's native handling |
| `Up` / `Down` | Move between rows and keep the column | Use the editor's native handling |
| `Enter` | Open the editor if allowed | Commit and keep the edited cell selected |
| `Escape` | Use the grid's normal handling | Discard the draft and keep the edited cell selected |

Arrow navigation establishes a current cell if none exists. Horizontal
navigation stops at the first and last visible columns, and vertical navigation
stops at the first and last rows. Tab stays in the grid at both ends of a row.

When a commit reorders the view, selection follows the edited row by identity.
If filtering removes that row, selection follows the data view's current row.

## Responsibilities

- `GridBinding` synchronizes the data view and the grid. It can generate
  columns from the schema or use the columns configured by the caller.
- `GridEditController` handles keyboard navigation and uses JavaFX's
  `editingCell` to determine whether an edit is active.
- `Binder.textCell()` supplies the in-place text editor for a manually
  configured editable column. The column's edit-commit handler writes the
  accepted value to the data row.

## Lookup cells

A manually configured column can use `Binder.lookupCell` with a lookup data
source, a key column, and a label column. The cell displays the label of the
stored key. If the lookup table has no matching row, the cell displays the key. Use
`Binder.lookupComparator` to sort a lookup column by this visible text using
the application locale.

Entering edit mode opens the dropdown with the stored key selected when it is
among the available choices. The dropdown takes its choices from the lookup
source's visible rows at the start of each edit. Up and Down move within the
dropdown. Selecting an option stages its key until Enter or Tab confirms it.
Enter keeps the cell selected, Tab and Shift+Tab commit before navigating, and
Escape discards the pending selection.

## Number and date cells

Manually configured columns can use `Binder.numberCell` for `BigDecimal`,
`Integer`, and `Long`, or `Binder.dateCell` for `LocalDate`. Both use an
in-place text field and the supplied application locale. Numeric input uses
the locale's decimal separator. Dates use the locale's short date order
and the same partial date completion as the form's date picker.

Enter and Tab apply valid values. Blank input clears the value. Invalid
input keeps the editor open with its text selected for correction. A red
border and a message below the cell explain the expected input. The feedback
clears when the draft changes or the edit ends. Escape discards the draft.

## Boolean columns

A manually configured boolean column can use `Binder.booleanColumn`.
A true value displays a centered lowercase `x`. False and null display
a blank cell. A primary click or Space toggles the value directly when
the grid and column are editable. A null value toggles to true. The cell
stays out of edit mode and takes part in normal grid navigation.

Text-based cell editors commit valid input when they lose focus. Clicking
another cell posts the edit before moving the selection. Manual editors discard
invalid input on focus loss. Generated editors retain it for correction.

## Pending edits in generated grids

Call `GridBinder.applyPendingEdits()` before Save. It returns true when
there is no active editor or the draft was accepted. Invalid input blocks
the operation and stays available for correction. The same check applies
before a change of current row or sort. An accepted edit can change the
row's position or remove it from the filtered view.

`GridBinder.cancelPendingEdits()` discards the active draft without
validating it. Closing the binder also discards an open draft. Neither
operation rolls back values already posted to the row.

## Sorting with an active editor

A sort request posts the active editor before rebuilding the view. A valid
value applies to the edited row, and the selection follows that row into
its new position. Invalid text cancels sorting and stays in the editor for
correction.
