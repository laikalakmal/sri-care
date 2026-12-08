package lk.sricare.accounts;

import java.io.IOException;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

@Component
@ConditionalOnProperty(name = "sri.auth-enabled", havingValue = "true")
class GatewayOnly extends OncePerRequestFilter {
    private final String secret;

    GatewayOnly(@Value("${sri.gateway-secret}") String secret) {
        if (secret.isBlank()) {
            throw new IllegalArgumentException("SRI_GATEWAY_SECRET must be configured");
        }
        this.secret = secret;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return "/internal/jwks".equals(request.getServletPath()) || request.getServletPath().startsWith("/actuator/");
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        if (BrowserSessions.sameSecret(secret, request.getHeader("X-Sri-Gateway-Key"))) {
            chain.doFilter(request, response);
            return;
        }
        response.sendError(HttpServletResponse.SC_FORBIDDEN);
    }
}
