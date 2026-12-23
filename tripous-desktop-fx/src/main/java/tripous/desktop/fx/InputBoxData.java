/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.desktop.fx;

/** Input prompt, accepted value and outcome of a single InputBox opening. */
public class InputBoxData {
    private String message = "Please, enter a value";
    private String value = "";
    private boolean numeric;
    private DialogInfo info;

    //  ● Construction
    /** Creates a request with an empty initial value. */
    public InputBoxData() {
    }

    //  ● Properties
    /** Returns the prompt shown above the editor. */
    public String message() {
        return message;
    }
    /** Supplies the prompt. */
    public InputBoxData setMessage(String value) {
        message = value;
        return this;
    }
    /** Returns the initial value until the user accepts a replacement. */
    public String value() {
        return value;
    }
    /** Supplies the initial or accepted value. */
    public InputBoxData setValue(String value) {
        this.value = value;
        return this;
    }
    /** Returns the numeric hint, reserved for compatibility without enforcing validation. */
    public boolean isNumeric() {
        return numeric;
    }
    /** Stores the numeric hint. */
    public InputBoxData setNumeric(boolean value) {
        numeric = value;
        return this;
    }
    /** Returns the completed dialog request. */
    public DialogInfo info() {
        return info;
    }
    /** Associates the completed request with this data. */
    void setInfo(DialogInfo value) {
        info = value;
    }
    /** Reports whether the user accepted the value. */
    public boolean result() {
        return info != null && info.result();
    }
}
