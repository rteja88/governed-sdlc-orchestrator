package com.example.orchestrator.security;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.List;

@ConfigurationProperties(prefix = "orchestrator.security")
public record OrchestratorSecurityProperties(List<UserAccount> users) {

    public record UserAccount(String username, String password, List<String> roles) {}
}
