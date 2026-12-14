package dev.dataclean.security;

import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.provisioning.InMemoryUserDetailsManager;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.www.BasicAuthenticationFilter;
import org.springframework.security.web.context.SecurityContextHolderFilter;

/**
 * Only the web application needs this: the worker has no HTTP endpoints. Health and the OpenAPI contract stay
 * public. Roles: ADMIN manages schemas and everything else; UPLOADER sends files and corrections; VIEWER reads.
 */
@Configuration(proxyBeanMethods = false)
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
@EnableWebSecurity
@EnableConfigurationProperties(DataCleanSecurityProperties.class)
class SecurityConfig {
    static final int MIN_PASSWORD_LENGTH = 12;

    SecurityConfig(DataCleanSecurityProperties properties) {
        requirePassword(properties.password(), "DATACLEAN_PASSWORD");
        requireOptionalAccount(properties.uploaderUsername(), properties.uploaderPassword(), "DATACLEAN_UPLOADER");
        requireOptionalAccount(properties.viewerUsername(), properties.viewerPassword(), "DATACLEAN_VIEWER");
        var names = new java.util.HashSet<String>();
        for (String name : java.util.Arrays.asList(properties.username(), properties.uploaderUsername(), properties.viewerUsername())) {
            if (hasValue(name) && !names.add(name)) throw new IllegalStateException("Each account needs a different username");
        }
    }

    private static boolean hasValue(String value) {
        return value != null && !value.isBlank();
    }

    private static void requirePassword(String password, String variable) {
        if (password == null || password.length() < MIN_PASSWORD_LENGTH) {
            throw new IllegalStateException(variable + " must be set and have at least " + MIN_PASSWORD_LENGTH + " characters");
        }
    }

    private static void requireOptionalAccount(String username, String password, String prefix) {
        if (!hasValue(username) && !hasValue(password)) return;
        if (!hasValue(username) || !hasValue(password)) {
            throw new IllegalStateException(prefix + "_USER and " + prefix + "_PASSWORD must be set together");
        }
        requirePassword(password, prefix + "_PASSWORD");
    }

    @Bean
    UserDetailsService userDetailsService(DataCleanSecurityProperties properties, PasswordEncoder encoder) {
        List<UserDetails> users = new ArrayList<>();
        users.add(account(properties.username(), properties.password(), "ADMIN", encoder));
        if (hasValue(properties.uploaderUsername())) {
            users.add(account(properties.uploaderUsername(), properties.uploaderPassword(), "UPLOADER", encoder));
        }
        if (hasValue(properties.viewerUsername())) {
            users.add(account(properties.viewerUsername(), properties.viewerPassword(), "VIEWER", encoder));
        }
        return new InMemoryUserDetailsManager(users);
    }

    private static UserDetails account(String username, String password, String role, PasswordEncoder encoder) {
        return User.withUsername(username).password(encoder.encode(password)).roles(role).build();
    }

    @Bean
    PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }

    @Bean
    Clock rateLimitClock() {
        return Clock.systemUTC();
    }

    @Bean
    SecurityFilterChain securityFilterChain(HttpSecurity http, DataCleanSecurityProperties properties, Clock clock)
            throws Exception {
        var limiter = new FixedWindowLimiter(properties.requestsPerMinute(), clock);
        http.authorizeHttpRequests(authorize -> authorize
                        .requestMatchers("/actuator/health", "/actuator/health/**", "/openapi.yaml").permitAll()
                        .requestMatchers(HttpMethod.POST, "/api/runs", "/api/runs/*/corrections")
                        .hasAnyRole("ADMIN", "UPLOADER")
                        .requestMatchers(HttpMethod.PUT, "/api/schemas/**").hasRole("ADMIN")
                        .requestMatchers("/api/**", "/actuator/**").authenticated()
                        .anyRequest().permitAll())
                .httpBasic(Customizer.withDefaults())
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .csrf(csrf -> csrf.disable())
                .addFilterBefore(new RateLimitFilter(limiter), SecurityContextHolderFilter.class)
                .addFilterAfter(new RequestedWithFilter(), BasicAuthenticationFilter.class);
        return http.build();
    }
}
