/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.samples.web;

import java.sql.SQLException;

import org.springframework.core.env.Environment;
import tripous.Strings;
import tripous.data.AppUserAccounts;
import tripous.samples.FirstAccountCreator;

/** Optional unattended installation for sample hosts. */
public final class FirstAccount {
    private final Environment configuration;
    private final String prefix;

    //  ● Construction
    /** Keeps the configuration source rather than retaining a password in the host. */
    public FirstAccount(Environment configuration, String application) {
        this.configuration = configuration;
        prefix = application + ".bootstrap.";
    }

    //  ● Bootstrap
    /** Checks the trimmed account limits before allowing automatic database creation. */
    public boolean hasCredentials() {
        String name = Strings.trim(configuration.getProperty(prefix + "user-name"));
        String fullName = Strings.trim(configuration.getProperty(prefix + "full-name"));
        return !name.isEmpty() && name.length() <= 64 && !fullName.isEmpty() && fullName.length() <= 96
                && !Strings.isBlank(configuration.getProperty(prefix + "password"));
    }
    /** Leaves an existing installation untouched even when its administrator needs recovery. */
    public void bootstrap(AppUserAccounts accounts) throws SQLException {
        bootstrap((userName, fullName, password) -> {
            if (!accounts.hasUsers()) {
                accounts.createFirstAdministrator(userName, fullName, password);
            }
        });
    }
    /** Forwards complete credentials to the application's own installation routine. */
    public void bootstrap(FirstAccountCreator createAccount) throws SQLException {
        if (hasCredentials()) {
            createAccount.create(configuration.getRequiredProperty(prefix + "user-name"),
                    configuration.getRequiredProperty(prefix + "full-name"),
                    configuration.getRequiredProperty(prefix + "password"));
        }
    }
}
