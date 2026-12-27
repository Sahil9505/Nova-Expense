package com.nova.auth.security;

import com.nova.common.config.JwtProperties;
import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;

import static org.assertj.core.api.Assertions.assertThatNoException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class JwtServiceProdGuardTest {

    @Test
    void prodRejectsDevFallbackSecret() {
        MockEnvironment env = new MockEnvironment().withProperty("spring.profiles.active", "prod");
        env.setActiveProfiles("prod");
        JwtProperties props = new JwtProperties(
                "nova-local-development-secret-do-not-use-in-production-0123456789",
                15L,
                30L
        );

        assertThatThrownBy(() -> new JwtService(props, env))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("JWT_SECRET");
    }

    @Test
    void prodRejectsShortOrBlankSecret() {
        MockEnvironment env = new MockEnvironment();
        env.setActiveProfiles("prod");

        assertThatThrownBy(() -> new JwtService(new JwtProperties("short", 15L, 30L), env))
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> new JwtService(new JwtProperties("   ", 15L, 30L), env))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void prodAcceptsStrongSecret() {
        MockEnvironment env = new MockEnvironment();
        env.setActiveProfiles("prod");
        JwtProperties props = new JwtProperties(
                "a-very-strong-production-secret-key-at-least-32-bytes",
                15L,
                30L
        );

        assertThatNoException().isThrownBy(() -> new JwtService(props, env));
    }
}
