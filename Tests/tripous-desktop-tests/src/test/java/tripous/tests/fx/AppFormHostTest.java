/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.tests.fx;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import javafx.scene.Scene;
import javafx.scene.control.TabPane;
import javafx.stage.Stage;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import tripous.Broadcaster;
import tripous.BroadcasterArgs;
import tripous.desktop.fx.AppForm;
import tripous.desktop.fx.AppFormPagerHandler;
import tripous.desktop.fx.FormContext;
import tripous.desktop.fx.FormDisplayMode;

import static org.junit.jupiter.api.Assertions.*;

/** Exercises D-0013 with live windows and counts calls before the disposed guard. */
public class AppFormHostTest extends FxTest {
    private final List<ListenerForm> forms = new ArrayList<>();
    private Stage stage;
    private TabPane pager;

    //  ● Hosts
    /** Opens two forms before attaching their pager to a window. */
    private void openWorkspace() {
        pager = new TabPane();
        var handler = new AppFormPagerHandler(pager);
        for (String id : List.of("A", "B")) {
            var context = FormContext.create(ListenerForm.class, FormDisplayMode.TabItem).setFormId(id);
            forms.add((ListenerForm) handler.showAppForm(context));
        }
        stage = new Stage();
        stage.setScene(new Scene(pager, 420, 230));
        stage.show();
        assertFalse(forms.getFirst().isSelectedForm());
        assertTrue(forms.getLast().isSelectedForm());
    }
    /** Sends the same application notification to all open forms. */
    private void send() {
        Broadcaster.send("DataModule.Saved", null, Map.of("ModuleName", "Sales"));
    }
    /** Cleans up even when a test finds a stale listener. */
    @AfterEach
    void cleanup() throws Exception {
        onFx(() -> {
            for (var form : forms) {
                form.closeForm();
                Broadcaster.remove(form);
            }
            if (stage != null) {
                stage.close();
            }
            return null;
        });
    }

    //  ● Subscription lifetime
    /** Waits one event turn to distinguish removal from synchronous reordering. */
    @Test
    void removesInactiveTab() throws Exception {
        onFx(() -> {
            openWorkspace();
            send();
            assertEquals(1, forms.getFirst().deliveries);
            pager.getTabs().remove(forms.getFirst().parentTabPage());
            return null;
        });
        onFx(() -> {
            send();
            assertEquals(1, forms.getFirst().deliveries, "Removed tab received another message");
            assertEquals(2, forms.getLast().deliveries);
            assertEquals(1, forms.getFirst().closures);
            return null;
        });
    }
    /** Closing the workspace ends both active and inactive subscriptions. */
    @Test
    void closesWorkspace() throws Exception {
        onFx(() -> {
            openWorkspace();
            send();
            stage.close();
            return null;
        });
        onFx(() -> {
            send();
            assertEquals(List.of(1, 1), forms.stream().map(form -> form.deliveries).toList());
            assertEquals(List.of(1, 1), forms.stream().map(form -> form.closures).toList());
            return null;
        });
    }
    /** A remove and insert within the same event must preserve the subscription. */
    @Test
    void retainsReorderedTab() throws Exception {
        onFx(() -> {
            openWorkspace();
            var tab = pager.getTabs().remove(0);
            pager.getTabs().add(tab);
            return null;
        });
        onFx(() -> {
            send();
            assertEquals(1, forms.getFirst().deliveries);
            assertFalse(forms.getFirst().isDisposed());
            return null;
        });
    }
    /** A transferred tab must follow its new window and ignore closure of its old one. */
    @Test
    void followsTransferredTab() throws Exception {
        onFx(() -> {
            openWorkspace();
            var previous = stage;
            stage = new Stage();
            try {
                var target = new TabPane();
                stage.setScene(new Scene(target, 420, 230));
                stage.show();
                target.getTabs().add(pager.getTabs().remove(0));
            } finally {
                previous.close();
            }
            return null;
        });
        onFx(() -> {
            send();
            assertEquals(1, forms.getFirst().deliveries);
            assertEquals(0, forms.getLast().deliveries);
            stage.close();
            send();
            assertEquals(1, forms.getFirst().deliveries);
            assertEquals(1, forms.getFirst().closures);
            return null;
        });
    }
    /** A plain dialog stage can be closed directly without a close request. */
    @Test
    void closesStandaloneStage() throws Exception {
        onFx(() -> {
            stage = new Stage();
            var context = FormContext.create(ListenerForm.class, FormDisplayMode.Dialog).setParentControl(stage);
            var form = (ListenerForm) context.createForm();
            forms.add(form);
            form.setup(context).toCompletableFuture().join();
            stage.show();
            send();
            stage.close();
            return null;
        });
        onFx(() -> {
            send();
            assertEquals(1, forms.getFirst().deliveries);
            assertEquals(1, forms.getFirst().closures);
            return null;
        });
    }

    /** Counts raw listener invocations and final closures independently. */
    public static class ListenerForm extends AppForm {
        private int deliveries;
        private int closures;

        //  ● Construction
        /** Allows creation through TypeStore. */
        public ListenerForm() {
        }

        //  ● Lifecycle
        /** Records notifications before the base class can ignore them. */
        @Override
        public void processBroadcasterMessage(BroadcasterArgs args) {
            if ("DataModule.Saved".equals(args.eventName())) {
                deliveries++;
            }
            super.processBroadcasterMessage(args);
        }
        /** Records final cleanup. */
        @Override
        protected void closed() {
            closures++;
        }
    }
}
