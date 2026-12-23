/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous;

import tripous.internal.json.JsonDefaultText;

import java.util.Arrays;
import java.util.Objects;

/**
 * Describes the next startup step and the setup options offered by the host.
 * The host supplies permissions and an optional suggested SQLite path separately.
 */
public record StartupInfo(@JsonProperty @JsonDefaultText("RequiresConnectionSetup") StartupStep step,
                          String[] supportedCultures,
                          @JsonProperty boolean canCreateFirstAccount, @JsonProperty boolean canSetUpDatabase,
                          @JsonProperty String defaultDatabasePath) {
    //  ● Construction
    /** Captures the host's startup state and copies the optional language codes. */
    public StartupInfo {
        Objects.requireNonNull(step, "step");
        supportedCultures = supportedCultures == null ? null : supportedCultures.clone();
    }
    /** Creates startup information without setup permissions or a suggested database path. */
    public StartupInfo(StartupStep step, String[] supportedCultures) {
        this(step, supportedCultures, false, false, null);
    }
    /** Creates startup information for a step without a language list. */
    public StartupInfo(StartupStep step) {
        this(step, null);
    }

    //  ● Startup resolution
    /** Resolves the next step without specifying login languages. */
    public static StartupInfo resolve(boolean requiresConnectionSetup, Boolean hasUsers, boolean signedIn) {
        return resolve(requiresConnectionSetup, hasUsers, signedIn, null);
    }
    /**
     * Gives connection setup precedence over account and sign-in state.
     * A null hasUsers means the host cannot yet report whether accounts exist.
     */
    public static StartupInfo resolve(boolean requiresConnectionSetup, Boolean hasUsers, boolean signedIn,
                                      String[] supportedCultures) {
        StartupStep step;
        if (requiresConnectionSetup) {
            step = StartupStep.RequiresConnectionSetup;
        } else if (hasUsers == null) {
            step = StartupStep.PreparingDatabase;
        } else if (!hasUsers) {
            step = StartupStep.RequiresFirstRun;
        } else {
            step = signedIn ? StartupStep.Ready : StartupStep.RequiresLogin;
        }
        return new StartupInfo(step, supportedCultures);
    }

    //  ● Properties
    /** Returns a copy of the login language codes, or null when the host supplied none. */
    @JsonProperty
    public String[] supportedCultures() {
        return supportedCultures == null ? null : supportedCultures.clone();
    }

    //  ● Copies
    /** Returns a copy with the specified startup step. */
    public StartupInfo withStep(StartupStep value) {
        return new StartupInfo(value, supportedCultures, canCreateFirstAccount, canSetUpDatabase, defaultDatabasePath);
    }
    /** Returns a copy with the specified login languages. */
    public StartupInfo withSupportedCultures(String[] value) {
        return new StartupInfo(step, value, canCreateFirstAccount, canSetUpDatabase, defaultDatabasePath);
    }
    /** Returns a copy with the host's first-account permission. */
    public StartupInfo withCanCreateFirstAccount(boolean value) {
        return new StartupInfo(step, supportedCultures, value, canSetUpDatabase, defaultDatabasePath);
    }
    /** Returns a copy with the host's database setup permission. */
    public StartupInfo withCanSetUpDatabase(boolean value) {
        return new StartupInfo(step, supportedCultures, canCreateFirstAccount, value, defaultDatabasePath);
    }
    /** Returns a copy with a suggested path on the host. */
    public StartupInfo withDefaultDatabasePath(String value) {
        return new StartupInfo(step, supportedCultures, canCreateFirstAccount, canSetUpDatabase, value);
    }

    //  ● Value semantics
    /** Compares the language codes in order, independently of array ownership. */
    @Override
    public boolean equals(Object other) {
        return other instanceof StartupInfo info && step == info.step
                && Arrays.equals(supportedCultures, info.supportedCultures)
                && canCreateFirstAccount == info.canCreateFirstAccount && canSetUpDatabase == info.canSetUpDatabase
                && Objects.equals(defaultDatabasePath, info.defaultDatabasePath);
    }
    /** Includes the language codes in the value hash. */
    @Override
    public int hashCode() {
        return Objects.hash(step, Arrays.hashCode(supportedCultures), canCreateFirstAccount, canSetUpDatabase,
                defaultDatabasePath);
    }
}
