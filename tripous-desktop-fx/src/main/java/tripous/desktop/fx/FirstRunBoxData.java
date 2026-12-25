/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.desktop.fx;

/** Account details accepted by the first-run or standard user dialog. */
public class FirstRunBoxData {
    private final boolean standardAccount;
    private String fullName;
    private String userName;
    private String password;
    private DialogInfo info;

    //  ● Construction
    /** Creates a first-run request. */
    public FirstRunBoxData() {
        this(false);
    }
    /** Selects the account creation prompt. */
    FirstRunBoxData(boolean standardAccount) {
        this.standardAccount = standardAccount;
    }

    //  ● Properties
    /** Reports whether to prompt for an ordinary active user. */
    boolean isStandardAccount() {
        return standardAccount;
    }
    /** Returns the accepted full name. */
    public String fullName() {
        return fullName;
    }
    /** Sets or clears the full name. */
    public FirstRunBoxData setFullName(String value) {
        fullName = value;
        return this;
    }
    /** Returns the accepted user name. */
    public String userName() {
        return userName;
    }
    /** Sets or clears the user name. */
    public FirstRunBoxData setUserName(String value) {
        userName = value;
        return this;
    }
    /** Returns the accepted unmodified password. */
    public String password() {
        return password;
    }
    /** Sets or clears the unmodified password. */
    public FirstRunBoxData setPassword(String value) {
        password = value;
        return this;
    }
    /** Returns the completed request. */
    public DialogInfo info() {
        return info;
    }
    /** Associates the completed request with this data. */
    void setInfo(DialogInfo value) {
        info = value;
    }
    /** Reports whether the user accepted the input. */
    public boolean result() {
        return info != null && info.result();
    }
}
