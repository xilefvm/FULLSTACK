package dev.dataclean.security;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Accounts and request limits for the web API. The administrator account is required and has no default
 * password. The uploader and viewer accounts are optional: an uploader can send files and corrections, and a
 * viewer can only read. Each optional account needs both a username and a password.
 */
@ConfigurationProperties("dataclean.security")
public record DataCleanSecurityProperties(String username, String password, int requestsPerMinute,
                                          String uploaderUsername, String uploaderPassword,
                                          String viewerUsername, String viewerPassword) {
}
