package dev.dataclean.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Limits API requests per client address. It runs before authentication, so repeated wrong passwords
 * are limited too. Behind a reverse proxy the address is the proxy's, so the limit is shared by its clients.
 */
final class RateLimitFilter extends OncePerRequestFilter {
    private static final int TOO_MANY_REQUESTS = 429;
    private final FixedWindowLimiter limiter;

    RateLimitFilter(FixedWindowLimiter limiter) {
        this.limiter = limiter;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return !request.getRequestURI().startsWith("/api/");
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        if (limiter.tryAcquire(request.getRemoteAddr())) {
            chain.doFilter(request, response);
            return;
        }
        response.setHeader("Retry-After", Long.toString(limiter.retryAfterSeconds()));
        response.sendError(TOO_MANY_REQUESTS, "Too many requests");
    }
}
