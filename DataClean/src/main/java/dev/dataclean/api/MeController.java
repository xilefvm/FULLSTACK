package dev.dataclean.api;

import java.util.List;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/** Lets the panel show only the actions the signed-in user may perform. */
@RestController
class MeController {
    record Me(String username, List<String> roles) {}

    @GetMapping("/api/me")
    Me me(Authentication authentication) {
        // Only the application roles: Spring also adds FACTOR_PASSWORD to password logins.
        return new Me(authentication.getName(), authentication.getAuthorities().stream()
                .map(GrantedAuthority::getAuthority)
                .filter(authority -> authority.startsWith("ROLE_"))
                .map(authority -> authority.substring("ROLE_".length()))
                .sorted()
                .toList());
    }
}
