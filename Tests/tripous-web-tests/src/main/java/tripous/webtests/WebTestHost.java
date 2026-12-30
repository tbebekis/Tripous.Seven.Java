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
import tripous.UserLevel;
import tripous.remoteops.RemOp;
import tripous.web.JteViewToStringConverter;
import tripous.web.TripousImageEndpoints;
import tripous.web.WebViewAttributes;
import tripous.webdesk.AjaxOperations;
import tripous.webdesk.WebDeskRegistry;

/** A loopback-only browser test host with in-memory authentication and optional temporary SQLite data. */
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
    /** Enables standard operations alongside this host's test operations. */
    @Bean
    static AjaxOperations ajaxOperations(AutowireCapableBeanFactory factory) {
        RemOp.initialize();
        var operations = new AjaxOperations(factory::createBean);
        operations.registerStandard();
        operations.register(TestOperation.class);
        return operations;
    }

    /** Registers an accessible and a restricted form for the lifetime of the test host. */
    @Bean
    static AutoCloseable workspaceDefinitions() {
        var dashboard = WebDeskRegistry.addForm("Dashboard", "Dashboard").setCustom(true)
                .setViewName("partials/webForm").setGroup("Workspace");
        var settings = WebDeskRegistry.addForm("Settings", "Settings").setCustom(true)
                .setViewName("partials/webForm").setSecurityLevel(UserLevel.Admin);
        WebDeskRegistry.forms().checkDescriptors();
        WebDeskRegistry.addFormCommands();
        WebDeskRegistry.checkCommands();
        var openDashboard = WebDeskRegistry.commands().get(dashboard.name()).setImageFileName("find.png");
        var openSettings = WebDeskRegistry.commands().get(settings.name());
        return () -> {
            WebDeskRegistry.commands().remove(openDashboard);
            WebDeskRegistry.commands().remove(openSettings);
            WebDeskRegistry.forms().remove(dashboard);
            WebDeskRegistry.forms().remove(settings);
        };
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
