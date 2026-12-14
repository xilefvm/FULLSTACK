package dev.dataclean.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.Set;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Protects state-changing API calls from cross-site request forgery without cookies. Browsers cannot add a
 * custom header to a cross-site request without a CORS preflight, and this API sends no CORS grants, so a
 * forged form or link cannot pass this check.
 */
final class RequestedWithFilter extends OncePerRequestFilter {
    static final String HEADER = "X-Requested-With";
    private static final Set<String> WRITE_METHODS = Set.of("POST", "PUT", "PATCH", "DELETE");

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return !request.getRequestURI().startsWith("/api/") || !WRITE_METHODS.contains(request.getMethod());
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        if (request.getHeader(HEADER) == null) {
            response.sendError(HttpServletResponse.SC_FORBIDDEN, "Missing " + HEADER + " header");
            return;
        }
        chain.doFilter(request, response);
    }
}
