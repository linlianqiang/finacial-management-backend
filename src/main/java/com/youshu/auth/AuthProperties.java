package com.youshu.auth;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties("youshu.auth")
public record AuthProperties(Duration tokenTtl) {
    public AuthProperties {
        if (tokenTtl == null || tokenTtl.isNegative() || tokenTtl.isZero()) {
            throw new IllegalArgumentException("token-ttl must be positive");
        }
    }
}
