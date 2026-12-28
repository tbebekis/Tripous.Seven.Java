/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.tests.fx;

import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.BooleanSupplier;
import javafx.animation.AnimationTimer;
import javafx.application.Platform;
import org.junit.jupiter.api.extension.BeforeAllCallback;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.extension.ExtensionContext;

import static org.junit.jupiter.api.Assertions.assertTrue;

/** Shares a single toolkit across all JavaFX test classes in a test run. */
@ExtendWith(FxTest.Toolkit.class)
public abstract class FxTest {
    //  ● JavaFX thread
    /** Runs a step on the JavaFX application thread and propagates its result. */
    protected static <T> T onFx(Callable<T> action) throws Exception {
        var task = new FutureTask<>(action);
        Platform.runLater(task);
        return task.get(10, TimeUnit.SECONDS);
    }
    /** Waits for a UI condition on a JavaFX pulse. */
    protected static void awaitFx(BooleanSupplier condition, String description) throws Exception {
        var ready = new CountDownLatch(1);
        var timer = onFx(() -> {
            var pulse = new AnimationTimer() {
                /** Signals when the requested state is visible. */
                @Override
                public void handle(long now) {
                    if (condition.getAsBoolean()) {
                        stop();
                        ready.countDown();
                    }
                }
            };
            pulse.start();
            return pulse;
        });
        if (!ready.await(10, TimeUnit.SECONDS)) {
            onFx(() -> {
                timer.stop();
                return null;
            });
            throw new TimeoutException(description);
        }
    }

    /** Starts JavaFX once and exits when the root test context closes. */
    static final class Toolkit implements BeforeAllCallback {
        //  ● JavaFX lifecycle
        /** Keeps the toolkit running between windows regardless of test order. */
        @Override
        public void beforeAll(ExtensionContext context) throws Exception {
            var store = context.getRoot().getStore(ExtensionContext.Namespace.create(Toolkit.class));
            if (store.get(Toolkit.class) == null) {
                var started = new CountDownLatch(1);
                Platform.startup(() -> {
                    Platform.setImplicitExit(false);
                    started.countDown();
                });
                store.put(Toolkit.class, (AutoCloseable) Platform::exit);
                assertTrue(started.await(10, TimeUnit.SECONDS), "JavaFX did not start");
            }
        }
    }
}
