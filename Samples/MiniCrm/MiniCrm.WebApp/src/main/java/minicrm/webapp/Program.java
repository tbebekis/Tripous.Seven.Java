/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package minicrm.webapp;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.security.autoconfigure.UserDetailsServiceAutoConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import tripous.web.WebViewAttributes;

/** Bootstraps the Mini CRM web host and its precompiled landing page. */
@SpringBootApplication(proxyBeanMethods = false, exclude = UserDetailsServiceAutoConfiguration.class)
@Import(WebViewAttributes.class)
@Controller
public class Program {
    //  ● Startup
    /** Starts the HTTPS application without opening a database. */
    public static void main(String[] args) {
        SpringApplication.run(Program.class, args);
    }
    /** Exposes only the landing page and its assets until application login is configured. */
    @Bean
    SecurityFilterChain security(HttpSecurity http) throws Exception {
        return http.authorizeHttpRequests(auth -> auth
                .requestMatchers(HttpMethod.GET, "/", "/_content/TripousJS/**", "/css/site.css", "/js/site.js").permitAll()
                .anyRequest().denyAll()).build();
    }

    //  ● Views
    /** Renders the initial Mini CRM page. */
    @GetMapping("/")
    public String home() {
        return "home";
    }
}
