package dev.dataclean.security;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

class SecurityConfigTest {
    @Test
    void refusesToStartWithoutAPassword() {
        assertThatThrownBy(() -> new SecurityConfig(new DataCleanSecurityProperties("admin", "", 120, null, null, null, null)))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("DATACLEAN_PASSWORD");
    }

    @Test
    void refusesShortPasswords() {
        assertThatThrownBy(() -> new SecurityConfig(new DataCleanSecurityProperties("admin", "short", 120, null, null, null, null)))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void acceptsAPasswordOfTheMinimumLength() {
        assertThatCode(() -> new SecurityConfig(new DataCleanSecurityProperties("admin",
                "x".repeat(SecurityConfig.MIN_PASSWORD_LENGTH), 120, null, null, null, null))).doesNotThrowAnyException();
    }

    @Test
    void optionalAccountsNeedBothUsernameAndAStrongPassword() {
        assertThatThrownBy(() -> new SecurityConfig(new DataCleanSecurityProperties("admin",
                "x".repeat(SecurityConfig.MIN_PASSWORD_LENGTH), 120, "uploader", null, null, null)))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("DATACLEAN_UPLOADER_USER and DATACLEAN_UPLOADER_PASSWORD");
        assertThatThrownBy(() -> new SecurityConfig(new DataCleanSecurityProperties("admin",
                "x".repeat(SecurityConfig.MIN_PASSWORD_LENGTH), 120, null, null, "viewer", "short")))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("DATACLEAN_VIEWER_PASSWORD");
    }

    @Test
    void accountsMustHaveDifferentUsernames() {
        String password = "x".repeat(SecurityConfig.MIN_PASSWORD_LENGTH);
        assertThatThrownBy(() -> new SecurityConfig(new DataCleanSecurityProperties("admin", password, 120,
                "admin", password, null, null)))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("Each account needs a different username");
    }
}
