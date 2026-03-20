package com.ratelimiter.gateway.filter;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.ratelimiter.common.dto.AuditEvent;
import com.ratelimiter.common.dto.RateLimitResult;
import com.ratelimiter.common.dto.RateLimitRule;
import com.ratelimiter.gateway.service.ClientKeyResolver;
import com.ratelimiter.gateway.service.RateLimiterService;
import com.ratelimiter.gateway.service.RuleConfigService;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.time.Instant;
import java.util.Map;

/**
 * Intercepts every request, resolves the client key, evaluates the rate limit,
 * and either passes the request through or returns HTTP 429.
 *
 * Sets standard rate-limit response headers on every response so clients
 * can implement back-off logic:
 *   X-RateLimit-Limit      — max requests in the window
 *   X-RateLimit-Remaining  — requests left before throttling
 *   X-RateLimit-Reset      — epoch second when the window resets
 *   Retry-After            — seconds to wait (only on 429)
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class RateLimiterFilter extends OncePerRequestFilter {

    private static final String TOPIC_AUDIT = "rate-limit-audit";

    private final ClientKeyResolver     clientKeyResolver;
    private final RuleConfigService     ruleConfigService;
    private final RateLimiterService    rateLimiterService;
    private final KafkaTemplate<String, AuditEvent> kafkaTemplate;
    private final ObjectMapper          objectMapper;

    @Override
    protected void doFilterInternal(HttpServletRequest request,
                                    HttpServletResponse response,
                                    FilterChain filterChain)
            throws ServletException, IOException {

        String clientKey  = clientKeyResolver.resolve(request);
        String path       = request.getRequestURI();
        RateLimitRule rule = ruleConfigService.resolve(clientKey, path);

        RateLimitResult result = rateLimiterService.evaluate(clientKey, rule);

        setRateLimitHeaders(response, result, rule);
        publishAuditEvent(result, request);

        if (result.isAllowed()) {
            filterChain.doFilter(request, response);
        } else {
            log.debug("Rate limit exceeded for clientKey={} rule={}", clientKey, rule.getRuleId());
            sendThrottledResponse(response, result);
        }
    }

    private void setRateLimitHeaders(HttpServletResponse response,
                                     RateLimitResult result,
                                     RateLimitRule rule) {
        response.setHeader("X-RateLimit-Limit",     String.valueOf(rule.getLimitCount()));
        response.setHeader("X-RateLimit-Remaining", String.valueOf(result.getRemainingTokens()));
        response.setHeader("X-RateLimit-Reset",     String.valueOf(result.getResetAtEpochSecond()));

        if (!result.isAllowed()) {
            long retryAfter = result.getResetAtEpochSecond() - Instant.now().getEpochSecond();
            response.setHeader("Retry-After", String.valueOf(Math.max(retryAfter, 1)));
        }
    }

    private void sendThrottledResponse(HttpServletResponse response,
                                       RateLimitResult result) throws IOException {
        response.setStatus(HttpStatus.TOO_MANY_REQUESTS.value());
        response.setContentType("application/json");
        String body = objectMapper.writeValueAsString(Map.of(
                "error",   "Too Many Requests",
                "ruleId",  result.getRuleId(),
                "resetAt", result.getResetAtEpochSecond()
        ));
        response.getWriter().write(body);
    }

    private void publishAuditEvent(RateLimitResult result, HttpServletRequest request) {
        try {
            AuditEvent event = AuditEvent.builder()
                    .clientKey(result.getClientKey())
                    .ruleId(result.getRuleId())
                    .allowed(result.isAllowed())
                    .remainingTokens(result.getRemainingTokens())
                    .requestPath(request.getRequestURI())
                    .requestMethod(request.getMethod())
                    .timestamp(Instant.now())
                    .build();
            kafkaTemplate.send(TOPIC_AUDIT, result.getClientKey(), event);
        } catch (Exception e) {
            // Audit failures must never block request processing
            log.warn("Failed to publish audit event: {}", e.getMessage());
        }
    }
}
