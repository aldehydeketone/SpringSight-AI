package com.mihir.springsightai.security;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.mihir.springsightai.auth.entity.User;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Rate limiting interceptor enforcing a limit of 20 requests per hour on AI endpoints.
 * Resilient design: Uses Redis if available, otherwise seamlessly falls back to an in-memory counter.
 * A Redis connection glitch will NEVER break file analysis.
 */
@Slf4j
@Component
public class RateLimitInterceptor implements HandlerInterceptor {

    private final ObjectProvider<RedisTemplate<String, Object>> redisTemplateProvider;
    private final ObjectMapper objectMapper;
    private final Clock clock;
    private static final int MAX_REQUESTS_PER_HOUR = 20;
    private static final Duration WINDOW_DURATION = Duration.ofHours(1);
    private static final int CLEANUP_THRESHOLD = 1000;

    // In-memory fallback map (userId -> immutable fixed-window counter)
    private final Map<Long, WindowCounter> inMemoryCounts = new ConcurrentHashMap<>();

    @org.springframework.beans.factory.annotation.Autowired
    public RateLimitInterceptor(ObjectProvider<RedisTemplate<String, Object>> redisTemplateProvider,
                                ObjectMapper objectMapper) {
        this(redisTemplateProvider, objectMapper, Clock.systemUTC());
    }

    RateLimitInterceptor(ObjectProvider<RedisTemplate<String, Object>> redisTemplateProvider,
                         ObjectMapper objectMapper,
                         Clock clock) {
        this.redisTemplateProvider = redisTemplateProvider;
        this.objectMapper = objectMapper;
        this.clock = clock;
    }

    private record WindowCounter(Instant windowStart, int count) {
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) throws Exception {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        
        if (authentication == null || !authentication.isAuthenticated() || !(authentication.getPrincipal() instanceof User)) {
            return true;
        }

        User user = (User) authentication.getPrincipal();
        Long userId = user.getId();
        int requestCount = 0;

        boolean countedByRedis = false;
        try {
            RedisTemplate<String, Object> redisTemplate = redisTemplateProvider.getIfAvailable();
            if (redisTemplate != null) {
                String key = "rate_limit::ai::" + userId;
                Long current = redisTemplate.opsForValue().increment(key, 1);
                if (current != null) {
                    if (current == 1) {
                        redisTemplate.expire(key, Duration.ofHours(1));
                    }
                    requestCount = current.intValue();
                    countedByRedis = true;
                }
            }
        } catch (Exception ex) {
            log.warn("[RateLimitInterceptor] Redis unavailable ({}). Gracefully falling back to in-memory rate limiting.", ex.getMessage());
        }

        if (!countedByRedis) {
            // In-memory counting fallback with 1-hour fixed-window reset
            Instant now = clock.instant();
            WindowCounter updated = inMemoryCounts.compute(userId, (k, existing) -> {
                if (existing == null || !now.isBefore(existing.windowStart().plus(WINDOW_DURATION))) {
                    return new WindowCounter(now, 1);
                }
                return new WindowCounter(existing.windowStart(), existing.count() + 1);
            });
            requestCount = updated.count();

            if (inMemoryCounts.size() > CLEANUP_THRESHOLD) {
                inMemoryCounts.entrySet().removeIf(
                        entry -> !now.isBefore(entry.getValue().windowStart().plus(WINDOW_DURATION))
                );
            }
        }

        if (requestCount > MAX_REQUESTS_PER_HOUR) {
            log.warn("[RateLimitInterceptor] Rate limit exceeded for userId={}", userId);
            
            response.setStatus(HttpStatus.TOO_MANY_REQUESTS.value());
            response.setContentType(MediaType.APPLICATION_JSON_VALUE);
            
            Map<String, Object> errorDetails = new HashMap<>();
            errorDetails.put("success", false);
            errorDetails.put("message", "Too many requests. You have exceeded the limit of 20 AI analysis requests per hour.");
            errorDetails.put("status", HttpStatus.TOO_MANY_REQUESTS.value());
            
            response.getWriter().write(objectMapper.writeValueAsString(errorDetails));
            return false;
        }

        return true;
    }
}
