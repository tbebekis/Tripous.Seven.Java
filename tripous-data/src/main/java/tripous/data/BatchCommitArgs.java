/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.data;

import java.sql.SQLException;
import java.util.Objects;

/** Callbacks, transaction size and progress for one synchronous TableSet batch at a time. */
public final class BatchCommitArgs {
    /** Prepares the item tree for the current iteration. */
    @FunctionalInterface
    public interface IBeforeFunc {
        /** Returns true to post the prepared item or false to skip this iteration. */
        boolean execute(BatchCommitArgs args) throws SQLException;
    }

    /** Decides whether the batch should continue after a posted or skipped iteration. */
    @FunctionalInterface
    public interface IAfterFunc {
        /** Returns true to continue. The last posted ID can be null or still uncommitted. */
        boolean execute(BatchCommitArgs args, Object lastPostedId) throws SQLException;
    }

    private final IBeforeFunc beforeFunc;
    private final IAfterFunc afterFunc;
    private final int transLimit;
    private int counter;
    private int postCounter;
    private Object tag;

    //  ● Construction
    /** Creates a batch with up to 300 posts per transaction. */
    public BatchCommitArgs(IBeforeFunc beforeFunc, IAfterFunc afterFunc) {
        this(beforeFunc, afterFunc, 300);
    }
    /** Requires a termination callback and a positive limit. A null before callback always posts. */
    public BatchCommitArgs(IBeforeFunc beforeFunc, IAfterFunc afterFunc, int transLimit) {
        this.afterFunc = Objects.requireNonNull(afterFunc, "afterFunc");
        if (transLimit <= 0) {
            throw new IllegalArgumentException("The transaction limit must be positive.");
        }
        this.beforeFunc = beforeFunc != null ? beforeFunc : args -> true;
        this.transLimit = transLimit;
    }

    //  ● Progress
    /** Returns the current zero-based iteration, including skips. */
    public int counter() {
        return counter;
    }
    /** Sets the current iteration for the batch driver. */
    void setCounter(int value) {
        counter = value;
    }
    /** Returns the number of completed posts, including posts in unconfirmed or rolled-back groups. */
    public int postCounter() {
        return postCounter;
    }
    /** Sets the number of completed posts for the batch driver. */
    void setPostCounter(int value) {
        postCounter = value;
    }

    //  ● Options
    /** Returns the maximum number of posts per transaction. */
    public int transLimit() {
        return transLimit;
    }
    /** Returns the preparation callback. */
    public IBeforeFunc beforeFunc() {
        return beforeFunc;
    }
    /** Returns the continuation callback. */
    public IAfterFunc afterFunc() {
        return afterFunc;
    }
    /** Returns optional caller state. */
    public Object tag() {
        return tag;
    }
    /** Sets optional caller state, retained across runs. */
    public void setTag(Object value) {
        tag = value;
    }
}
