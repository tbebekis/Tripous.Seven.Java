/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.webtests;

import org.springframework.beans.factory.config.AutowireCapableBeanFactory;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import tripous.StartupInfo;
import tripous.web.JteViewToStringConverter;
import tripous.web.TripousImageEndpoints;
import tripous.web.WebViewAttributes;
import tripous.webdesk.AjaxOperations;

/** A loopback-only browser test host with in-memory authentication and no database. */
@SpringBootApplication(proxyBeanMethods = false)
@Import({WebViewAttributes.class, JteViewToStringConverter.class, TripousImageEndpoints.class})
@Controller
public class WebTestHost {
    //  ● Startup
    /** Runs the test host for a manual browser check. */
    public static void main(String[] args) {
        SpringApplication.run(WebTestHost.class, args);
    }

    //  ● Ajax
    /** Registers only the operations of this host and creates them through Spring. */
    @Bean
    static AjaxOperations ajaxOperations(AutowireCapableBeanFactory factory) {
        var operations = new AjaxOperations(factory::createBean);
        operations.register(TestOperation.class);
        return operations;
    }

    //  ● Views
    /** Renders a typed Tripous startup model with a request-specific message. */
    @GetMapping("/")
    public String home(@RequestParam(name = "message", defaultValue = "Welcome to Tripous") String message,
                       Model model) {
        model.addAttribute("info", StartupInfo.resolve(false, true, false));
        model.addAttribute("message", message);
        return "home";
    }
    /** Supplies a fresh session token after authentication for both Ajax and logout. */
    @GetMapping("/workspace")
    public String workspace(CsrfToken token, Model model) {
        model.addAttribute("token", token.getToken());
        return "workspace";
    }
}
