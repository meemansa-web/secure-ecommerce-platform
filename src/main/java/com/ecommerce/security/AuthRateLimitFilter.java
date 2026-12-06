package com.ecommerce.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.Deque;
import java.util.Iterator;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedDeque;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Bounded, single-instance in-memory sliding-window rate limiter for authentication endpoints.
 * Relies strictly on HttpServletRequest#getRemoteAddr() so untrusted clients cannot bypass limits
 * by spoofing X-Forwarded-For headers (configure server.forward-headers-strategy ONLY behind trusted proxies).
 * Note: Enforces per-instance limits only; multi-replica deployments must enforce distributed rate
 * limiting at the reverse proxy, API gateway, WAF, or Redis tier.
 */
@Component
public class AuthRateLimitFilter extends OncePerRequestFilter {

    private static final long WINDOW_MILLIS = 60_000L;
    private static final int DEFAULT_MAX_TRACKED_KEYS = 10_000;
    private static final int CLEANUP_EVERY_N_REQUESTS = 128;
    private static final Set<String> PROTECTED_PATHS = Set.of(
            "/api/auth/login",
            "/api/auth/register",
            "/api/auth/otp/send",
            "/api/auth/otp/verify-login",
            "/api/vendors/register"
    );

    private final int maxRequestsPerMinute;
    private final int maxTrackedKeys;
    private final ConcurrentHashMap<String, Deque<Long>> requestTimestamps = new ConcurrentHashMap<>();
    private final AtomicInteger requestCounter = new AtomicInteger(0);

    @Autowired
    public AuthRateLimitFilter(@Value("${app.rate-limit.auth-requests-per-minute:30}") int maxRequestsPerMinute) {
        this(maxRequestsPerMinute, DEFAULT_MAX_TRACKED_KEYS);
    }

    AuthRateLimitFilter(int maxRequestsPerMinute, int maxTrackedKeys) {
        this.maxRequestsPerMinute = Math.max(1, maxRequestsPerMinute);
        this.maxTrackedKeys = Math.max(16, maxTrackedKeys);
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        if (!"POST".equalsIgnoreCase(request.getMethod())) {
            return true;
        }
        String normalizedPath = normalizeRequestPath(request);
        return !PROTECTED_PATHS.contains(normalizedPath);
    }

    @Override
    protected void doFilterInternal(
            HttpServletRequest request,
            HttpServletResponse response,
            FilterChain filterChain
    ) throws ServletException, IOException {
        long now = System.currentTimeMillis();
        long cutoff = now - WINDOW_MILLIS;

        if (requestCounter.incrementAndGet() % CLEANUP_EVERY_N_REQUESTS == 0
                || requestTimestamps.size() >= maxTrackedKeys) {
            evictExpiredEntries(cutoff);
        }

        String normalizedPath = normalizeRequestPath(request);
        String clientKey = resolveClientIp(request) + ":" + normalizedPath;
        Deque<Long> timestamps = requestTimestamps.get(clientKey);
        if (timestamps == null) {
            if (requestTimestamps.size() >= maxTrackedKeys) {
                evictOldestKey();
            }
            Deque<Long> fresh = new ConcurrentLinkedDeque<>();
            Deque<Long> existing = requestTimestamps.putIfAbsent(clientKey, fresh);
            timestamps = existing != null ? existing : fresh;
        }

        boolean allowed;
        long retryAfterSeconds = 60L;

        synchronized (timestamps) {
            while (!timestamps.isEmpty() && timestamps.peekFirst() < cutoff) {
                timestamps.pollFirst();
            }
            if (timestamps.size() >= maxRequestsPerMinute) {
                Long oldest = timestamps.peekFirst();
                long remainingMillis = oldest != null ? Math.max(1000L, WINDOW_MILLIS - (now - oldest)) : WINDOW_MILLIS;
                retryAfterSeconds = Math.max(1L, (remainingMillis + 999L) / 1000L);
                allowed = false;
            } else {
                timestamps.addLast(now);
                allowed = true;
            }
        }

        if (!allowed) {
            response.setHeader("Retry-After", String.valueOf(retryAfterSeconds));
            SecurityErrorResponseWriter.writeError(
                    response,
                    HttpStatus.TOO_MANY_REQUESTS.value(),
                    HttpStatus.TOO_MANY_REQUESTS.getReasonPhrase(),
                    "Too many authentication requests. Please wait " + retryAfterSeconds + " seconds and try again.",
                    request.getRequestURI()
            );
            return;
        }

        filterChain.doFilter(request, response);
    }

    int getTrackedKeyCount() {
        return requestTimestamps.size();
    }

    private void evictExpiredEntries(long cutoff) {
        Iterator<Map.Entry<String, Deque<Long>>> it = requestTimestamps.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<String, Deque<Long>> entry = it.next();
            Deque<Long> dq = entry.getValue();
            synchronized (dq) {
                while (!dq.isEmpty() && dq.peekFirst() < cutoff) {
                    dq.pollFirst();
                }
                if (dq.isEmpty()) {
                    it.remove();
                }
            }
        }
    }

    private void evictOldestKey() {
        Iterator<String> keys = requestTimestamps.keySet().iterator();
        if (keys.hasNext()) {
            requestTimestamps.remove(keys.next());
        }
    }

    private String normalizeRequestPath(HttpServletRequest request) {
        String rawUri = request.getRequestURI();
        if (rawUri == null || rawUri.isBlank()) {
            return "";
        }
        String contextPath = request.getContextPath();
        String path = rawUri;
        if (contextPath != null && !contextPath.isEmpty() && path.startsWith(contextPath)) {
            path = path.substring(contextPath.length());
        }
        String[] rawSegments = path.split("/");
        StringBuilder normalized = new StringBuilder();
        for (String segment : rawSegments) {
            int semiIdx = segment.indexOf(';');
            String clean = semiIdx >= 0 ? segment.substring(0, semiIdx) : segment;
            if (clean.isEmpty() || ".".equals(clean)) {
                continue;
            }
            if ("..".equals(clean)) {
                int lastSlash = normalized.lastIndexOf("/");
                if (lastSlash >= 0) {
                    normalized.delete(lastSlash, normalized.length());
                }
                continue;
            }
            normalized.append('/').append(clean);
        }
        return normalized.length() == 0 ? "/" : normalized.toString();
    }

    private String resolveClientIp(HttpServletRequest request) {
        String remoteAddr = request.getRemoteAddr();
        return (remoteAddr != null && !remoteAddr.isBlank()) ? remoteAddr.trim() : "unknown";
    }
}
