package dev.dataclean.security;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

class SecurityConfigTest {
    @Test
    void refusesToStartWithoutAPassword() {
        assertThatThrownBy(() -> new SecurityConfig(new DataCleanSecurityProperties("admin", "", 120)))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("DATACLEAN_PASSWORD");
    }

    @Test
    void refusesShortPasswords() {
        assertThatThrownBy(() -> new SecurityConfig(new DataCleanSecurityProperties("admin", "short", 120)))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void acceptsAPasswordOfTheMinimumLength() {
        assertThatCode(() -> new SecurityConfig(new DataCleanSecurityProperties("admin",
                "x".repeat(SecurityConfig.MIN_PASSWORD_LENGTH), 120))).doesNotThrowAnyException();
    }
}
