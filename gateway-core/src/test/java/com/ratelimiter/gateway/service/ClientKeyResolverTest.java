package com.ratelimiter.gateway.service;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;

import static org.assertj.core.api.Assertions.assertThat;

class ClientKeyResolverTest {

    private ClientKeyResolver resolver;

    @BeforeEach
    void setUp() {
        resolver = new ClientKeyResolver();
    }

    @Test
    @DisplayName("Should prefer X-Api-Key header over all others")
    void shouldPreferApiKey() {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader("X-Api-Key", "abc-123");
        request.addHeader("X-Forwarded-For", "1.2.3.4");

        assertThat(resolver.resolve(request)).isEqualTo("apikey:abc-123");
    }

    @Test
    @DisplayName("Should build tenant composite key when both tenant and user headers present")
    void shouldBuildTenantCompositeKey() {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader("X-Tenant-Id", "acme");
        request.addHeader("X-User-Id", "user-99");

        assertThat(resolver.resolve(request)).isEqualTo("tenant:acme:user-99");
    }

    @Test
    @DisplayName("Should fall back to X-Forwarded-For first IP")
    void shouldUseFirstForwardedIp() {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader("X-Forwarded-For", "10.0.0.1, 172.16.0.1");

        assertThat(resolver.resolve(request)).isEqualTo("ip:10.0.0.1");
    }

    @Test
    @DisplayName("Should fall back to remote address when no headers present")
    void shouldFallBackToRemoteAddr() {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setRemoteAddr("192.168.1.50");

        assertThat(resolver.resolve(request)).isEqualTo("ip:192.168.1.50");
    }

    @Test
    @DisplayName("Should trim whitespace from API key header")
    void shouldTrimApiKeyWhitespace() {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader("X-Api-Key", "  my-key  ");

        assertThat(resolver.resolve(request)).isEqualTo("apikey:my-key");
    }
}
