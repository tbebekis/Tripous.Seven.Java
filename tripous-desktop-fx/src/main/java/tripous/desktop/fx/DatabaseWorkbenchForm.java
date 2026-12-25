/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.desktop.fx;

import java.util.function.Consumer;

import javafx.scene.control.SplitPane;
import tripous.data.Db;

/** Hosts the connection explorer and an interactive SQL console in one form. */
public class DatabaseWorkbenchForm extends AppForm {
    private final DbConnectionExplorerControl explorer = new DbConnectionExplorerControl();
    private final SqlConsoleControl console = new SqlConsoleControl();
    private final Consumer<DbConnectionExplorerEventArgs> selectConnection =
            args -> console.setConnection(args.connectionInfo());
    private final Consumer<DbConnectionExplorerSqlTextEventArgs> showSql = args -> {
        console.setConnection(args.connectionInfo());
        console.showSqlText(args.sqlText());
    };
    private final Runnable requestClose = this::closeForm;

    //  ● Construction
    /** Places the explorer on the left with an adjustable initial width of 320 pixels. */
    public DatabaseWorkbenchForm() {
        explorer.setPrefWidth(320);
        SplitPane.setResizableWithParent(explorer, false);
        var split = new SplitPane(explorer, console) {
            private boolean positioned;

            /** Waits for the initial host width, then leaves divider positioning to the user. */
            @Override
            protected void layoutChildren() {
                if (!positioned && getWidth() > 0) {
                    positioned = true;
                    setDividerPositions(Math.min(0.5, explorer.getPrefWidth() / getWidth()));
                }
                super.layoutChildren();
            }
        };
        setCenter(split);
    }

    //  ● Form lifecycle
    /** Subscribes before the first selection is made, including the empty-list notification. */
    @Override
    protected void formInitialize() {
        super.formInitialize();
        explorer.addConnectionSelectedListener(selectConnection);
        explorer.addOpenSqlRequestedListener(selectConnection);
        explorer.addSqlTextRequestedListener(showSql);
        console.addCloseRequestedListener(requestClose);
        explorer.setConnections(Db.connections().list());
    }
    /** Keeps the host available for the entire SQL batch. */
    @Override
    public boolean canCloseForm() {
        return !console.isExecuting() && super.canCloseForm();
    }
    /** Disconnects the controls on normal close and failed initialization. */
    @Override
    protected void closed() {
        explorer.removeConnectionSelectedListener(selectConnection);
        explorer.removeOpenSqlRequestedListener(selectConnection);
        explorer.removeSqlTextRequestedListener(showSql);
        console.removeCloseRequestedListener(requestClose);
        super.closed();
    }

    //  ● Properties
    /** Returns the explorer for this opening. */
    public DbConnectionExplorerControl connectionExplorer() {
        return explorer;
    }
    /** Returns the SQL console for this opening. */
    public SqlConsoleControl interactiveSql() {
        return console;
    }
}
