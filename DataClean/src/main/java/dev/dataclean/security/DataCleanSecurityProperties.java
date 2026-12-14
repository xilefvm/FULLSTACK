package dev.dataclean.security;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Credentials and request limits for the web API. The password has no default: the web application
 * refuses to start without one, so an installation cannot run with a well-known secret.
 */
@ConfigurationProperties("dataclean.security")
public record DataCleanSecurityProperties(String username, String password, int requestsPerMinute) {
}
