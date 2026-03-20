package com.ratelimiter.gateway.redis;

import com.ratelimiter.common.dto.RateLimitResult;
import com.ratelimiter.common.dto.RateLimitRule;
import com.ratelimiter.common.enums.RateLimitAlgorithm;
import com.ratelimiter.gateway.service.RateLimiterService;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Integration tests for the sliding window algorithm.
 * Uses Testcontainers to spin up a real Redis instance — no mocking.
 * This proves the Lua script logic under realistic conditions.
 */
@Testcontainers
@SpringBootTest
class SlidingWindowIntegrationTest {

    @Container
    static GenericContainer<?> redis =
            new GenericContainer<>(DockerImageName.parse("redis:7-alpine"))
                    .withExposedPorts(6379);

    @DynamicPropertySource
    static void redisProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.data.redis.host", redis::getHost);
        registry.add("spring.data.redis.port", () -> redis.getMappedPort(6379));
    }

    @Autowired
    private RateLimiterService rateLimiterService;

    @Autowired
    private StringRedisTemplate redisTemplate;

    private RateLimitRule rule;

    @BeforeEach
    void setUp() {
        // Flush Redis before each test for isolation
        redisTemplate.getConnectionFactory().getConnection().serverCommands().flushAll();

        rule = RateLimitRule.builder()
                .ruleId("test-rule")
                .algorithm(RateLimitAlgorithm.SLIDING_WINDOW)
                .limitCount(5)
                .windowSeconds(60)
                .failOpen(true)
                .build();
    }

    @Test
    @DisplayName("Should allow requests up to the limit")
    void shouldAllowUpToLimit() {
        for (int i = 0; i < 5; i++) {
            RateLimitResult result = rateLimiterService.evaluate("client:test", rule);
            assertThat(result.isAllowed()).isTrue();
            assertThat(result.getRemainingTokens()).isEqualTo(4 - i);
        }
    }

    @Test
    @DisplayName("Should deny the request that exceeds the limit")
    void shouldDenyOnExceedingLimit() {
        for (int i = 0; i < 5; i++) {
            rateLimiterService.evaluate("client:test", rule);
        }
        RateLimitResult result = rateLimiterService.evaluate("client:test", rule);
        assertThat(result.isAllowed()).isFalse();
        assertThat(result.getRemainingTokens()).isEqualTo(0);
    }

    @Test
    @DisplayName("Should isolate counters per client key")
    void shouldIsolatePerClientKey() {
        // Exhaust client A
        for (int i = 0; i < 5; i++) {
            rateLimiterService.evaluate("client:A", rule);
        }
        // Client B should still be allowed
        RateLimitResult resultB = rateLimiterService.evaluate("client:B", rule);
        assertThat(resultB.isAllowed()).isTrue();
    }

    @Test
    @DisplayName("Should include correct metadata in the result")
    void shouldReturnCorrectMetadata() {
        RateLimitResult result = rateLimiterService.evaluate("client:meta", rule);
        assertThat(result.getRuleId()).isEqualTo("test-rule");
        assertThat(result.getClientKey()).isEqualTo("client:meta");
        assertThat(result.getResetAtEpochSecond()).isGreaterThan(0);
    }
}
