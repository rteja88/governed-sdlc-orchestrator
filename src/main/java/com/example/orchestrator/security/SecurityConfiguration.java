package com.example.orchestrator.security;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.provisioning.InMemoryUserDetailsManager;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.http.HttpMethod;
import org.springframework.util.StringUtils;
import org.springframework.boot.context.properties.EnableConfigurationProperties;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

@Configuration
@EnableConfigurationProperties(OrchestratorSecurityProperties.class)
public class SecurityConfiguration {

    private static final Set<String> ALLOWED_ROLES = Set.of("RUN_VIEWER", "RUN_OPERATOR", "APPROVER");

    @Bean
    PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }

    @Bean
    UserDetailsService userDetailsService(
            OrchestratorSecurityProperties properties,
            PasswordEncoder passwordEncoder
    ) {
        List<UserDetails> accounts = new ArrayList<>();
        Set<String> usernames = new HashSet<>();

        for (OrchestratorSecurityProperties.UserAccount account : properties.users()) {
            boolean hasUsername = StringUtils.hasText(account.username());
            boolean hasPassword = StringUtils.hasText(account.password());
            if (!hasUsername && !hasPassword) {
                continue;
            }
            if (!hasUsername || !hasPassword) {
                throw new IllegalStateException("Each configured orchestrator account needs both a username and password.");
            }
            if (!usernames.add(account.username())) {
                throw new IllegalStateException("Orchestrator usernames must be unique.");
            }
            if (account.roles() == null || account.roles().isEmpty()
                    || !ALLOWED_ROLES.containsAll(account.roles())) {
                throw new IllegalStateException("Orchestrator accounts must use RUN_VIEWER, RUN_OPERATOR, or APPROVER roles.");
            }
            accounts.add(User.withUsername(account.username())
                    .password(passwordEncoder.encode(account.password()))
                    .roles(account.roles().toArray(String[]::new))
                    .build());
        }

        if (accounts.isEmpty()) {
            throw new IllegalStateException("Configure at least one orchestrator account using the ORCHESTRATOR_*_USERNAME and PASSWORD environment variables.");
        }
        return new InMemoryUserDetailsManager(accounts);
    }

    @Bean
    SecurityFilterChain securityFilterChain(HttpSecurity http) throws Exception {
        return http
                .csrf(csrf -> csrf.disable())
                .authorizeHttpRequests(authorize -> authorize
                        .requestMatchers("/actuator/health", "/", "/index.html", "/styles.css", "/app.js",
                                "/favicon.ico", "/s/**", "/api/v1/links").permitAll()
                        .requestMatchers(HttpMethod.GET, "/api/v1/links/*/stats")
                                .hasAnyRole("RUN_VIEWER", "RUN_OPERATOR", "APPROVER")
                        .requestMatchers(HttpMethod.GET, "/api/v1/orchestrator/reliability-metrics")
                                .hasAnyRole("RUN_VIEWER", "RUN_OPERATOR", "APPROVER")
                        .requestMatchers(HttpMethod.POST, "/api/v1/orchestrator/runs/*/hitl/**")
                                .hasRole("APPROVER")
                        .requestMatchers(HttpMethod.GET, "/api/v1/orchestrator/runs/**")
                                .hasAnyRole("RUN_VIEWER", "RUN_OPERATOR", "APPROVER")
                        .requestMatchers("/api/v1/orchestrator/**")
                                .hasAnyRole("RUN_OPERATOR", "APPROVER")
                        .requestMatchers("/error").permitAll()
                        .anyRequest().denyAll())
                .httpBasic(Customizer.withDefaults())
                .build();
    }
}
