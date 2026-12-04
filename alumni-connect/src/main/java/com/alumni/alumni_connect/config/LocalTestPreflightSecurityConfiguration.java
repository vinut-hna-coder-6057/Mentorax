package com.alumni.alumni_connect.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.core.annotation.Order;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;

/** Isolates local verification routes; each controller enforces its own local secret token. */
@Configuration
@Profile("local-test")
public class LocalTestPreflightSecurityConfiguration {
    @Bean
    @Order(0)
    SecurityFilterChain localPreflightSecurityFilterChain(HttpSecurity http) throws Exception {
        return http
                .securityMatcher(request -> "POST".equals(request.getMethod())
                        && ("/__local-test/preflight".equals(request.getServletPath())
                        || "/__local-test/provision-dataset-v2".equals(request.getServletPath())))
                .csrf(csrf -> csrf.disable())
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(auth -> auth.anyRequest().permitAll())
                .build();
    }
}
