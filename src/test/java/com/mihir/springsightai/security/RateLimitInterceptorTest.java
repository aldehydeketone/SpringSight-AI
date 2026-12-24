package com.mihir.springsightai.security;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.mihir.springsightai.auth.entity.User;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class RateLimitInterceptorTest {

    @AfterEach
    void clearSecurityContext() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void inMemoryFallbackBlocks21stRequestAndResetsAfterOneHour() throws Exception {
        User user = new User();
        user.setId(77L);
        user.setEmail("ratelimit@example.com");
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(user, null, List.of())
        );

        @SuppressWarnings("unchecked")
        ObjectProvider<RedisTemplate<String, Object>> redisProvider = mock(ObjectProvider.class);
        when(redisProvider.getIfAvailable()).thenReturn(null);

        MutableClock clock = new MutableClock(Instant.parse("2026-12-24T10:00:00Z"));
        RateLimitInterceptor interceptor = new RateLimitInterceptor(redisProvider, new ObjectMapper(), clock);

        for (int i = 1; i <= 20; i++) {
            MockHttpServletResponse res = new MockHttpServletResponse();
            boolean allowed = interceptor.preHandle(new MockHttpServletRequest(), res, new Object());
            assertThat(allowed).as("Request %d should be allowed", i).isTrue();
        }

        MockHttpServletResponse blocked = new MockHttpServletResponse();
        boolean allowed21 = interceptor.preHandle(new MockHttpServletRequest(), blocked, new Object());
        assertThat(allowed21).isFalse();
        assertThat(blocked.getStatus()).isEqualTo(429);
        assertThat(blocked.getContentAsString()).contains("Too many requests");

        // Advance clock by 1 hour — window resets and requests are allowed again.
        clock.advanceSeconds(3600);
        MockHttpServletResponse afterReset = new MockHttpServletResponse();
        boolean allowedAfterReset = interceptor.preHandle(new MockHttpServletRequest(), afterReset, new Object());
        assertThat(allowedAfterReset).isTrue();
    }

    @Test
    void enforcesExactLimitUnderConcurrentRequestsForSameUser() throws Exception {
        @SuppressWarnings("unchecked")
        ObjectProvider<RedisTemplate<String, Object>> redisProvider = mock(ObjectProvider.class);
        when(redisProvider.getIfAvailable()).thenReturn(null);

        MutableClock clock = new MutableClock(Instant.parse("2026-12-24T10:00:00Z"));
        RateLimitInterceptor interceptor = new RateLimitInterceptor(redisProvider, new ObjectMapper(), clock);

        int totalThreads = 30;
        ExecutorService pool = Executors.newFixedThreadPool(totalThreads);
        CountDownLatch ready = new CountDownLatch(totalThreads);
        CountDownLatch start = new CountDownLatch(1);
        AtomicInteger allowedCount = new AtomicInteger(0);
        AtomicInteger rejectedCount = new AtomicInteger(0);

        List<Future<?>> futures = new ArrayList<>();
        for (int i = 0; i < totalThreads; i++) {
            futures.add(pool.submit(() -> {
                User user = new User();
                user.setId(88L);
                user.setEmail("concurrent@example.com");
                SecurityContextHolder.getContext().setAuthentication(
                        new UsernamePasswordAuthenticationToken(user, null, List.of())
                );
                try {
                    ready.countDown();
                    start.await();
                    MockHttpServletResponse res = new MockHttpServletResponse();
                    boolean allowed = interceptor.preHandle(new MockHttpServletRequest(), res, new Object());
                    if (allowed) {
                        allowedCount.incrementAndGet();
                    } else if (res.getStatus() == 429) {
                        rejectedCount.incrementAndGet();
                    }
                } finally {
                    SecurityContextHolder.clearContext();
                }
                return null;
            }));
        }

        ready.await();
        start.countDown();
        for (Future<?> future : futures) {
            future.get();
        }
        pool.shutdown();

        assertThat(allowedCount.get()).isEqualTo(20);
        assertThat(rejectedCount.get()).isEqualTo(10);
    }

    @Test
    void maintainsIndependentRateLimitsPerUser() throws Exception {
        @SuppressWarnings("unchecked")
        ObjectProvider<RedisTemplate<String, Object>> redisProvider = mock(ObjectProvider.class);
        when(redisProvider.getIfAvailable()).thenReturn(null);

        MutableClock clock = new MutableClock(Instant.parse("2026-12-24T10:00:00Z"));
        RateLimitInterceptor interceptor = new RateLimitInterceptor(redisProvider, new ObjectMapper(), clock);

        // Exhaust user 101's 20-request quota
        authenticateAs(101L);
        for (int i = 1; i <= 20; i++) {
            assertThat(interceptor.preHandle(new MockHttpServletRequest(), new MockHttpServletResponse(), new Object()))
                    .isTrue();
        }
        MockHttpServletResponse user101Blocked = new MockHttpServletResponse();
        assertThat(interceptor.preHandle(new MockHttpServletRequest(), user101Blocked, new Object())).isFalse();
        assertThat(user101Blocked.getStatus()).isEqualTo(429);

        // User 202 must still have a full independent quota
        authenticateAs(202L);
        MockHttpServletResponse user202Allowed = new MockHttpServletResponse();
        assertThat(interceptor.preHandle(new MockHttpServletRequest(), user202Allowed, new Object())).isTrue();
    }

    private void authenticateAs(Long userId) {
        User user = new User();
        user.setId(userId);
        user.setEmail("user" + userId + "@example.com");
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(user, null, List.of())
        );
    }

    private static final class MutableClock extends Clock {
        private Instant current;

        private MutableClock(Instant initial) {
            this.current = initial;
        }

        void advanceSeconds(long seconds) {
            this.current = this.current.plusSeconds(seconds);
        }

        @Override
        public ZoneId getZone() {
            return ZoneId.of("UTC");
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return current;
        }
    }
}
