package dev.dataclean.security;

import java.time.Clock;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.provisioning.InMemoryUserDetailsManager;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.www.BasicAuthenticationFilter;
import org.springframework.security.web.context.SecurityContextHolderFilter;

/**
 * Only the web application needs this: the worker has no HTTP endpoints. Health and the OpenAPI contract stay
 * public; everything else under /api and /actuator requires the configured user.
 */
@Configuration(proxyBeanMethods = false)
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
@EnableWebSecurity
@EnableConfigurationProperties(DataCleanSecurityProperties.class)
class SecurityConfig {
    static final int MIN_PASSWORD_LENGTH = 12;

    SecurityConfig(DataCleanSecurityProperties properties) {
        if (properties.password() == null || properties.password().length() < MIN_PASSWORD_LENGTH) {
            throw new IllegalStateException("DATACLEAN_PASSWORD must be set and have at least "
                    + MIN_PASSWORD_LENGTH + " characters");
        }
    }

    @Bean
    UserDetailsService userDetailsService(DataCleanSecurityProperties properties, PasswordEncoder encoder) {
        return new InMemoryUserDetailsManager(org.springframework.security.core.userdetails.User
                .withUsername(properties.username())
                .password(encoder.encode(properties.password()))
                .roles("USER")
                .build());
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
