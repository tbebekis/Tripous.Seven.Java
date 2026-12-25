/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.desktop.fx;

import tripous.JsonIgnore;

/** Login prompt, accepted credentials and outcome returned to the application. */
public class LoginBoxData {
    private String userName = "";
    private String password = "";
    private String cultureCode = "";
    private String[] supportedCultures = {"en-US"};
    private String message = "";
    private boolean canChangeServer;
    private boolean changeServerRequested;
    private DialogInfo info;

    //  ● Construction
    /** Creates a login request with profile language selected by default. */
    public LoginBoxData() {
    }

    //  ● Properties
    /** Returns the initial or accepted user name. */
    public String userName() {
        return userName;
    }
    /** Supplies the user name for the next attempt. */
    public LoginBoxData setUserName(String value) {
        userName = value;
        return this;
    }
    /** Returns the accepted password with all whitespace preserved. */
    @JsonIgnore
    public String password() {
        return password;
    }
    /** Stores or clears the password without pre-filling the editor. */
    public LoginBoxData setPassword(String value) {
        password = value;
        return this;
    }
    /** Returns the requested culture or null when the user accepted the profile language. */
    public String cultureCode() {
        return cultureCode;
    }
    /** Selects an initial culture if available. */
    public LoginBoxData setCultureCode(String value) {
        cultureCode = value;
        return this;
    }
    /** Returns a copy of the supported culture codes in display order. */
    public String[] supportedCultures() {
        return supportedCultures.clone();
    }
    /** Supplies the culture choices available in addition to the profile language. */
    public LoginBoxData setSupportedCultures(String... values) {
        supportedCultures = values == null ? new String[0] : values.clone();
        return this;
    }
    /** Returns the application's message for this attempt. */
    public String message() {
        return message;
    }
    /** Supplies a message such as the reason for a previous failure. */
    public LoginBoxData setMessage(String value) {
        message = value;
        return this;
    }
    /** Reports whether to offer server selection. */
    public boolean canChangeServer() {
        return canChangeServer;
    }
    /** Enables server selection for a remote client. */
    public LoginBoxData setCanChangeServer(boolean value) {
        canChangeServer = value;
        return this;
    }
    /** Reports whether the user cancelled specifically to change servers. */
    public boolean changeServerRequested() {
        return changeServerRequested;
    }
    /** Records the server selection request for this opening. */
    void setChangeServerRequested(boolean value) {
        changeServerRequested = value;
    }
    /** Returns the completed dialog request. */
    public DialogInfo info() {
        return info;
    }
    /** Associates the completed request with this data. */
    void setInfo(DialogInfo value) {
        info = value;
    }
    /** Reports whether credentials were accepted for authentication. */
    public boolean result() {
        return info != null && info.result();
    }
}
