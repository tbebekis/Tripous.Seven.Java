/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.desktop.fx;

import java.util.Map;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;

import javafx.application.Platform;
import javafx.event.Event;
import javafx.event.EventHandler;
import javafx.event.EventTarget;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.Control;
import javafx.scene.control.Tab;
import javafx.scene.control.TabPane;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.BorderPane;
import javafx.stage.Stage;
import javafx.stage.Window;
import javafx.stage.WindowEvent;
import javafx.util.Subscription;
import tripous.Broadcaster;
import tripous.BroadcasterArgs;
import tripous.IBroadcasterListener;

/** Base of a workspace or dialog form with an explicit, single-use lifecycle. */
public class AppForm extends BorderPane implements IBroadcasterListener {
    private final CompletableFuture<Void> startup = new CompletableFuture<>();
    private final CompletableFuture<Void> closure = new CompletableFuture<>();
    private final EventHandler<Event> closeRequest = this::handleCloseRequest;
    private final EventHandler<WindowEvent> windowHidden = event -> hostHidden();
    private Subscription tabSubscription = Subscription.EMPTY;
    private Window observedWindow;
    private FormContext context;
    private String titleText;
    private boolean setupDone;
    private boolean broadcasterRegistered;
    private boolean initialized;
    private boolean closableByUser = true;
    private ModalResult pendingModalResult = ModalResult.None;
    private boolean checkingClose;
    private boolean closing;
    private volatile boolean disposed;

    //  ● Private methods
    /** Prevents a form from taking over another form's host. */
    private void checkHost(FormContext value) {
        var host = value.parentControl();
        if (host instanceof Tab tab) {
            if (value.displayMode() != FormDisplayMode.TabItem || tab.getContent() != null && tab.getContent() != this) {
                throw new IllegalStateException("A tab form requires an available tab.");
            }
        } else if (host instanceof Stage stage) {
            if (value.displayMode() != FormDisplayMode.Dialog
                    || stage.getScene() != null && stage.getScene().getRoot() != this) {
                throw new IllegalStateException("A dialog form requires an available stage.");
            }
        }
    }
    /** Follows a host transfer while retaining the last window during temporary visual detachment. */
    private void observeWindow(Window window) {
        if (window != null && window != observedWindow) {
            releaseWindow();
            observedWindow = window;
            window.addEventHandler(WindowEvent.WINDOW_HIDDEN, windowHidden);
        }
    }
    /** Stops observing the window before releasing any host controls. */
    private void releaseWindow() {
        if (observedWindow != null) {
            observedWindow.removeEventHandler(WindowEvent.WINDOW_HIDDEN, windowHidden);
            observedWindow = null;
        }
    }
    /** Waits for synchronous tab reordering to finish before treating removal as final. */
    private void observeTab(Tab tab) {
        var membership = tab.tabPaneProperty().subscribe((previous, current) -> {
            if (current == null) {
                Platform.runLater(() -> {
                    if (tab.getTabPane() == null) {
                        hostHidden();
                    }
                });
            }
        });
        var window = tab.tabPaneProperty().flatMap(TabPane::sceneProperty)
                .flatMap(Scene::windowProperty).subscribe(this::observeWindow);
        tabSubscription = membership.and(window);
    }
    /** Installs the form and routes host close requests through the same veto. */
    private void attachHost() {
        var tab = parentTabPage();
        var stage = parentWindow();
        if (tab != null) {
            observeTab(tab);
            tab.setClosable(closableByUser);
            tab.addEventFilter(Tab.TAB_CLOSE_REQUEST_EVENT, closeRequest);
            tab.setContent(this);
        } else if (stage != null) {
            observeWindow(stage);
            stage.addEventFilter(WindowEvent.WINDOW_CLOSE_REQUEST, closeRequest);
            if (stage.getScene() == null) {
                stage.setScene(new Scene(this));
            }
        }
    }
    /** Prevents native close handling from bypassing the form or running twice. */
    private void handleCloseRequest(Event event) {
        event.consume();
        if (closableByUser) {
            DesktopExceptionHandler.observe(requestUserClose());
        }
    }
    /** Removes the default listener even when an overriding cleanup hook fails. */
    private void removeListener() {
        if (broadcasterRegistered) {
            Broadcaster.remove(this);
            broadcasterRegistered = false;
        }
    }
    /** Ends the opening independently of temporary changes to the visual tree. */
    private void release() {
        disposed = true;
        try {
            if (setupDone) {
                unregisterBroadcaster();
            }
        } finally {
            removeListener();
            detachHost();
        }
    }
    /** Releases the host even when custom subscription cleanup fails. */
    private void detachHost() {
        tabSubscription.unsubscribe();
        tabSubscription = Subscription.EMPTY;
        releaseWindow();
        var tab = parentTabPage();
        var stage = parentWindow();
        if (tab != null) {
            tab.removeEventFilter(Tab.TAB_CLOSE_REQUEST_EVENT, closeRequest);
            if (tab.getContent() == this || tab.getContent() == null) {
                tab.setContent(null);
                if (tab.getTabPane() != null) {
                    tab.getTabPane().getTabs().remove(tab);
                }
            }
        } else if (stage != null) {
            stage.removeEventFilter(WindowEvent.WINDOW_CLOSE_REQUEST, closeRequest);
            if (stage.isShowing() && stage.getScene() != null && stage.getScene().getRoot() == this) {
                stage.close();
            }
        }
    }
    /** Stops the startup sequence if an initialization hook closes the form. */
    private void initializeForm() {
        setTitleText(context.title());
        if (!disposed) {
            setup();
        }
        if (disposed) {
            return;
        }
        setupDone = true;
        registerBroadcaster();
        if (disposed) {
            return;
        }
        attachHost();
        if (!disposed) {
            formInitializing();
        }
        if (!disposed) {
            formInitialize();
        }
        if (!disposed) {
            initialized = true;
            formInitialized();
        }
        if (!disposed) {
            start().whenComplete((ignored, failure) -> {
                if (Platform.isFxApplicationThread()) {
                    finishStart(failure);
                } else {
                    Platform.runLater(() -> finishStart(failure));
                }
            });
        }
    }
    /** Finalizes asynchronous startup on the JavaFX thread without reviving a closed form. */
    private void finishStart(Throwable failure) {
        if (disposed) {
            return;
        }
        if (failure == null) {
            startup.complete(null);
        } else {
            endOpening(failure);
        }
    }

    //  ● Construction
    /** Creates an unregistered form. Setup begins after construction. */
    public AppForm() {
        getStyleClass().add("app-form");
        addEventHandler(KeyEvent.KEY_PRESSED, event -> {
            if (!disposed && !event.isConsumed() && processKeyDown(event)) {
                event.consume();
            }
        });
    }

    //  ● Initialization
    /** Checks the JavaFX thread before changing UI state. */
    static void checkFxThread() {
        if (!Platform.isFxApplicationThread()) {
            throw new IllegalStateException("Form operations require the JavaFX application thread.");
        }
    }
    /** Configures and starts this opening once, returning its asynchronous startup outcome. */
    public final CompletionStage<Void> setup(FormContext value) {
        checkFxThread();
        Objects.requireNonNull(value, "context");
        if (disposed || context != null && context != value) {
            throw new IllegalStateException("A form cannot be reused for a different opening.");
        }
        if (context == null) {
            checkHost(value);
            value.setForm(this);
            context = value;
            try {
                initializeForm();
            } catch (RuntimeException failure) {
                finishStart(failure);
            }
        }
        return startup.minimalCompletionStage();
    }
    /** Configures the form after its context and initial title are available. */
    protected void setup() {
    }
    /** Processes the opening options before initializing controls. */
    protected void formInitializing() {
        processFormOptions();
    }
    /** Interprets application-specific context options. */
    protected void processFormOptions() {
    }
    /** Initializes controls and bindings once. */
    protected void formInitialize() {
    }
    /** Runs after the initialization flag is set and before startup. */
    protected void formInitialized() {
    }
    /** Starts asynchronous work without blocking the JavaFX thread. */
    protected CompletionStage<Void> start() {
        return CompletableFuture.completedFuture(null);
    }

    //  ● Subscriptions
    /** Registers once after setup. An inactive tab remains subscribed until the opening ends. */
    protected void registerBroadcaster() {
        if (setupDone && !disposed && !broadcasterRegistered) {
            Broadcaster.add(this);
            broadcasterRegistered = true;
        }
    }
    /** Releases the subscription on final closure or failed startup after setup. */
    protected void unregisterBroadcaster() {
        removeListener();
    }

    //  ● Notifications and keyboard
    /** Delivers messages on the JavaFX thread and ignores queued callbacks after close. */
    @Override
    public void processBroadcasterMessage(BroadcasterArgs args) {
        if (args == null || disposed) {
            return;
        }
        if (Platform.isFxApplicationThread()) {
            handleBroadcasterEvent(args.eventName(), args.params());
        } else {
            Platform.runLater(() -> {
                if (!disposed) {
                    handleBroadcasterEvent(args.eventName(), args.params());
                }
            });
        }
    }
    /** Handles a named application notification. */
    protected void handleBroadcasterEvent(String eventName, Map<String, Object> args) {
    }
    /** Allows specialized forms to choose the first focusable control in a container. */
    protected Control findFirstFocusableControl(Parent container) {
        return null;
    }
    /** Receives keys left unhandled by child controls. */
    protected boolean processKeyDown(KeyEvent event) {
        return event.getCode() == KeyCode.ESCAPE && processEscapeKey();
    }
    /** Treats Escape in a dialog as an attempt to cancel the form. */
    protected boolean processEscapeKey() {
        if (!isModal()) {
            return false;
        }
        setModalResult(ModalResult.Cancel);
        return true;
    }

    //  ● Closing
    /** Routes native close gestures and tab menu actions through the form's close policy. */
    CompletionStage<Boolean> requestUserClose() {
        if (isModal()) {
            setModalResult(ModalResult.Cancel);
            return CompletableFuture.completedStage(isDisposed());
        }
        return CompletableFuture.completedStage(closeForm());
    }
    /** Lets the host observe completion after the form's final cleanup hook. */
    final CompletionStage<Void> closure() {
        return closure.minimalCompletionStage();
    }
    /** Lets an in-progress close finish before handling a forced window hide. */
    private void hostHidden() {
        if (!disposed) {
            if (checkingClose || closing) {
                Platform.runLater(() -> endOpening(null));
            } else {
                endOpening(null);
            }
        }
    }
    /** Releases a failed opening or a form whose host has already disappeared. */
    final void endOpening(Throwable failure) {
        if (disposed) {
            return;
        }
        try {
            release();
            closed();
        } catch (RuntimeException | Error cleanup) {
            if (failure == null) {
                failure = cleanup;
            } else if (cleanup != failure) {
                failure.addSuppressed(cleanup);
            }
        }
        if (failure == null) {
            startup.cancel(false);
            closure.complete(null);
        } else {
            startup.completeExceptionally(failure);
            closure.completeExceptionally(failure);
        }
    }
    /** Returns the requested outcome during a modal close attempt, or None for a direct close. */
    protected final ModalResult pendingModalResult() {
        return pendingModalResult;
    }
    /** Checks the pending request before publishing its result or returning any data. */
    public boolean canCloseForm() {
        return true;
    }
    /** Attempts to close the form. Overrides delegate to this method for validation and cleanup. */
    public boolean closeForm() {
        checkFxThread();
        if (context == null || disposed || checkingClose || closing) {
            return false;
        }
        checkingClose = true;
        try {
            if (!canCloseForm()) {
                return false;
            }
        } finally {
            checkingClose = false;
        }
        closing = true;
        Object previous = context.resultData();
        try {
            if (pendingModalResult != ModalResult.None) {
                context.setModalResult(pendingModalResult);
                passResultBack();
            }
            closing();
            release();
        } catch (RuntimeException | Error failure) {
            if (!disposed) {
                context.setModalResult(ModalResult.None);
                context.setResultData(previous);
            } else {
                startup.completeExceptionally(failure);
                closure.completeExceptionally(failure);
            }
            throw failure;
        } finally {
            closing = false;
        }
        startup.cancel(false);
        try {
            closed();
            closure.complete(null);
        } catch (RuntimeException | Error failure) {
            closure.completeExceptionally(failure);
            throw failure;
        }
        return true;
    }
    /** Supplies result data to the caller for an accepted dialog outcome. */
    protected void passResultBack() {
    }
    /** Runs while the accepted form is still hosted. */
    protected void closing() {
    }
    /** Releases application resources after removal or failed startup. */
    protected void closed() {
    }
    /** Reports whether the form has ended its lifetime. */
    @Override
    public final boolean isDisposed() {
        return disposed;
    }
    /** Reports whether an accepted close is in progress. */
    public boolean isClosing() {
        return closing;
    }
    /** Returns the accepted result or None for a non-modal form. */
    public ModalResult modalResult() {
        return isModal() ? context.modalResult() : ModalResult.None;
    }
    /** Attempts to close a dialog with the specified outcome. */
    public void setModalResult(ModalResult value) {
        Objects.requireNonNull(value, "modal result");
        checkFxThread();
        if (!isModal() || disposed || checkingClose || closing || value == ModalResult.None
                || pendingModalResult != ModalResult.None) {
            return;
        }
        pendingModalResult = value;
        try {
            closeForm();
        } finally {
            pendingModalResult = ModalResult.None;
        }
    }

    //  ● Hosting
    /** Returns the opening context, or null before setup. */
    public FormContext context() {
        return context;
    }
    /** Returns the identifier for this opening. */
    public String formId() {
        return context.formId();
    }
    /** Returns the optional host. */
    public EventTarget parentControl() {
        return context == null ? null : context.parentControl();
    }
    /** Returns the owning tab, if any. */
    public Tab parentTabPage() {
        return parentControl() instanceof Tab tab ? tab : null;
    }
    /** Returns the tab pane containing the owning tab, if any. */
    public TabPane parentTabControl() {
        return parentTabPage() == null ? null : parentTabPage().getTabPane();
    }
    /** Returns the dialog stage, if any. */
    public Stage parentWindow() {
        return parentControl() instanceof Stage stage ? stage : null;
    }
    /** Reports whether this opening uses dialog semantics. */
    public boolean isModal() {
        return context != null && context.displayMode() == FormDisplayMode.Dialog;
    }
    /** Reports whether setup has finished. */
    public boolean isSetupDone() {
        return setupDone;
    }
    /** Reports whether the synchronous initialization hooks have completed. */
    public boolean isFormInitialized() {
        return initialized;
    }
    /** Reports whether the user can request closure through the host. */
    public boolean closableByUser() {
        return closableByUser;
    }
    /** Updates the user close policy without restricting application-initiated closure. */
    protected void setClosableByUser(boolean value) {
        closableByUser = value;
        if (parentTabPage() != null) {
            parentTabPage().setClosable(value);
        }
    }
    /** Reports whether the form's tab is selected. */
    public boolean isSelectedForm() {
        return parentTabPage() != null && parentTabPage().isSelected();
    }
    /** Selects this form's tab without restarting the form. */
    public void setAsSelectedForm() {
        var pane = parentTabControl();
        if (pane != null) {
            pane.getSelectionModel().select(parentTabPage());
        }
    }
    /** Returns the current form title. */
    public String titleText() {
        return titleText;
    }
    /** Updates the title shown by the host. */
    public void setTitleText(String value) {
        if (!Objects.equals(titleText, value)) {
            titleText = value;
            titleTextChanged();
        }
    }
    /** Synchronizes the title with the tab or dialog. */
    protected void titleTextChanged() {
        if (parentTabPage() != null) {
            parentTabPage().setText(titleText);
        }
        if (parentWindow() != null) {
            parentWindow().setTitle(titleText);
        }
    }
}
