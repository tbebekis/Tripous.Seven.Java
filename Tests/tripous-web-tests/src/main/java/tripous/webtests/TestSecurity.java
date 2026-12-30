/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.webtests;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.crypto.factory.PasswordEncoderFactories;
import org.springframework.security.provisioning.InMemoryUserDetailsManager;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.csrf.HttpSessionCsrfTokenRepository;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;

/** Session authentication for the loopback test application only. */
@Configuration(proxyBeanMethods = false)
public class TestSecurity {
    //  ● Authentication
    /** Defines a disposable user for manual and automated browser tests. */
    @Bean
    UserDetailsService users() {
        var encoder = PasswordEncoderFactories.createDelegatingPasswordEncoder();
        return new InMemoryUserDetailsManager(User.withUsername("demo")
                .password(encoder.encode("demo")).roles("USER").build());
    }
    /** Keeps public test resources accessible and sends status codes for Ajax failures. */
    @Bean
    SecurityFilterChain security(HttpSecurity http) throws Exception {
        var ajax = PathPatternRequestMatcher.withDefaults().matcher("/Ajax/Execute");
        var tokens = new HttpSessionCsrfTokenRepository();
        tokens.setHeaderName("RequestVerificationToken");
        tokens.setParameterName("__RequestVerificationToken");
        return http.authorizeHttpRequests(auth -> auth
                        .requestMatchers("/workspace", "/Ajax/**").authenticated()
                        .anyRequest().permitAll())
                .csrf(csrf -> csrf.csrfTokenRepository(tokens))
                .formLogin(login -> login.defaultSuccessUrl("/workspace", true).permitAll())
                .logout(logout -> logout.logoutSuccessUrl("/").permitAll())
                .exceptionHandling(errors -> errors
                        .defaultAuthenticationEntryPointFor((request, response, error) -> response.setStatus(401), ajax)
                        .accessDeniedHandler((request, response, error) -> {
                            var auth = SecurityContextHolder.getContext().getAuthentication();
                            response.setStatus(ajax.matches(request) && auth == null ? 401 : 403);
                        }))
                .build();
    }
}
