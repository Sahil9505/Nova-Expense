package com.nova.common.security;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.nova.common.api.ApiResponse;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.time.Instant;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Simple in-memory fixed-window rate limiter for auth and AI copilot endpoints.
 * Limits per client IP (respecting X-Forwarded-For behind Caddy/reverse proxy).
 */
@Component
public class RateLimitFilter extends OncePerRequestFilter {

    private static final long WINDOW_SECONDS = 60L;

    private final boolean enabled;
    private final ObjectMapper objectMapper;
    private final Map<String, WindowCounter> counters = new ConcurrentHashMap<>();

    public RateLimitFilter(
            @Value("${nova.rate-limit.enabled:true}") boolean enabled,
            ObjectMapper objectMapper) {
        this.enabled = enabled;
        this.objectMapper = objectMapper;
    }

    @Override
    protected void doFilterInternal(
            HttpServletRequest request,
            HttpServletResponse response,
            FilterChain filterChain) throws ServletException, IOException {
        if (!enabled || !"POST".equalsIgnoreCase(request.getMethod())) {
            filterChain.doFilter(request, response);
            return;
        }

        int limit = limitForPath(request.getRequestURI());
        if (limit <= 0) {
            filterChain.doFilter(request, response);
            return;
        }

        String clientKey = resolveClientIp(request) + ":" + bucketForPath(request.getRequestURI());
        long currentWindow = Instant.now().getEpochSecond() / WINDOW_SECONDS;
        WindowCounter counter = counters.compute(clientKey, (k, existing) -> {
            if (existing == null || existing.window != currentWindow) {
                return new WindowCounter(currentWindow);
            }
            return existing;
        });

        if (counter.count.incrementAndGet() > limit) {
            response.setStatus(HttpStatus.TOO_MANY_REQUESTS.value());
            response.setHeader("Retry-After", String.valueOf(WINDOW_SECONDS));
            response.setContentType(MediaType.APPLICATION_JSON_VALUE);
            objectMapper.writeValue(
                    response.getWriter(),
                    ApiResponse.error("Too many requests. Please try again shortly.", Map.of("code", "RATE_LIMIT_EXCEEDED"))
            );
            return;
        }

        filterChain.doFilter(request, response);
    }

    private int limitForPath(String path) {
        if ("/api/auth/login".equals(path)) return 10;
        if ("/api/auth/register".equals(path)) return 5;
        if (path != null && path.startsWith("/api/ai/copilot")) return 20;
        return 0;
    }

    private String bucketForPath(String path) {
        if (path != null && path.startsWith("/api/ai/copilot")) return "/api/ai/copilot";
        return path == null ? "" : path;
    }

    private String resolveClientIp(HttpServletRequest request) {
        String forwarded = request.getHeader("X-Forwarded-For");
        if (forwarded != null && !forwarded.isBlank()) {
            return forwarded.split(",")[0].trim();
        }
        return request.getRemoteAddr();
    }

    private static final class WindowCounter {
        final long window;
        final AtomicInteger count = new AtomicInteger(0);

        WindowCounter(long window) {
            this.window = window;
        }
    }
}
