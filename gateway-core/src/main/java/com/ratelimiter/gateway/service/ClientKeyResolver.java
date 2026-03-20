package com.ratelimiter.gateway.service;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

/**
 * Resolves the rate-limit key from an incoming HTTP request.
 *
 * Priority order:
 *   1. X-Api-Key header          → "apikey:{value}"
 *   2. X-Tenant-Id + X-User-Id   → "tenant:{tenantId}:{userId}"
 *   3. X-Forwarded-For header    → "ip:{first-ip}"
 *   4. Remote address fallback   → "ip:{remoteAddr}"
 *
 * Normalization mirrors the SUPI/GPSI/MSISDN pattern from the IIR system:
 * a single canonical key regardless of which identifier the caller presents.
 */
@Component
public class ClientKeyResolver {

    private static final String PREFIX_API_KEY = "apikey";
    private static final String PREFIX_TENANT  = "tenant";
    private static final String PREFIX_IP      = "ip";

    public String resolve(HttpServletRequest request) {
        String apiKey = request.getHeader("X-Api-Key");
        if (StringUtils.hasText(apiKey)) {
            return PREFIX_API_KEY + ":" + apiKey.trim();
        }

        String tenantId = request.getHeader("X-Tenant-Id");
        String userId   = request.getHeader("X-User-Id");
        if (StringUtils.hasText(tenantId) && StringUtils.hasText(userId)) {
            return PREFIX_TENANT + ":" + tenantId.trim() + ":" + userId.trim();
        }

        String forwarded = request.getHeader("X-Forwarded-For");
        if (StringUtils.hasText(forwarded)) {
            // X-Forwarded-For can be a comma-separated list; take the first (original client)
            String firstIp = forwarded.split(",")[0].trim();
            return PREFIX_IP + ":" + firstIp;
        }

        return PREFIX_IP + ":" + request.getRemoteAddr();
    }
}
