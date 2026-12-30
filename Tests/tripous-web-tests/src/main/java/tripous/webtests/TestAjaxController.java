/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.webtests;

import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.RestController;
import tripous.AppUser;
import tripous.UserContext;
import tripous.UserLevel;
import tripous.web.IViewToStringConverter;
import tripous.webdesk.AjaxOperations;
import tripous.webdesk.WebDeskAjaxController;

/** Supplies the test application's authenticated identity to WebDesk. */
@RestController
public final class TestAjaxController extends WebDeskAjaxController {
    //  ● Construction
    /** Uses the same renderer as the other test controllers. */
    public TestAjaxController(IViewToStringConverter converter, AjaxOperations operations) {
        super(converter, operations);
    }

    //  ● Session
    /** Maps the signed-in test account to the Tripous identity. */
    @Override
    protected UserContext getUserContext() {
        var auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null || !auth.isAuthenticated() || !"demo".equals(auth.getName())) {
            return null;
        }
        return new UserContext(AppUser.builder().userName(auth.getName()).userLevel(UserLevel.User).build());
    }
}
