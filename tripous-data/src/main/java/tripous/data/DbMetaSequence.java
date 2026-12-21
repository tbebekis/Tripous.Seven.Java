/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.data;

/** Describes a database sequence or generator. */
public class DbMetaSequence extends DbMetaObject {
    private long currentValue;
    private long initialValue;
    private long incrementBy;

    //  ● Construction
    /** Creates an empty sequence description. */
    public DbMetaSequence() {
    }

    //  ● Properties
    /** Returns the reported current value. */
    public long currentValue() {
        return currentValue;
    }
    /** Sets the reported current value. */
    public void setCurrentValue(long currentValue) {
        this.currentValue = currentValue;
    }
    /** Returns the initial value. */
    public long initialValue() {
        return initialValue;
    }
    /** Sets the initial value. */
    public void setInitialValue(long initialValue) {
        this.initialValue = initialValue;
    }
    /** Returns the sequence increment. */
    public long incrementBy() {
        return incrementBy;
    }
    /** Sets the sequence increment. */
    public void setIncrementBy(long incrementBy) {
        this.incrementBy = incrementBy;
    }
}
