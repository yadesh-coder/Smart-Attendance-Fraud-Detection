package com.smartattendance.cloud.face;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.net.URI;

/**
 * Configuration for the stateless remote cloud-ml inference service.
 * Enforces HTTPS for remote hosts; allows plain HTTP only for loopback hosts
 * when explicitly enabled via ML_ALLOW_LOOPBACK_HTTP=true.
 */
@Component
public class MlClientProperties {

    private final boolean enabled;
    private final String baseUrl;
    private final String internalSecret;
    private final int connectTimeoutMs;
    private final int readTimeoutMs;
    private final int maxConcurrent;
    private final boolean allowLoopbackHttp;

    public MlClientProperties(
            @Value("${cloud.ml.enabled:false}") boolean enabled,
            @Value("${cloud.ml.url:}") String baseUrl,
            @Value("${cloud.ml.internal-secret:}") String internalSecret,
            @Value("${cloud.ml.connect-timeout-ms:3000}") int connectTimeoutMs,
            @Value("${cloud.ml.read-timeout-ms:15000}") int readTimeoutMs,
            @Value("${cloud.ml.max-concurrent-requests:2}") int maxConcurrent,
            @Value("${cloud.ml.allow-loopback-http:false}") boolean allowLoopbackHttp
    ) {
        this.enabled = enabled;
        this.baseUrl = baseUrl == null ? "" : baseUrl.trim().replaceAll("/+$", "");
        this.internalSecret = internalSecret == null ? "" : internalSecret;
        this.connectTimeoutMs = Math.max(500, Math.min(connectTimeoutMs, 15_000));
        this.readTimeoutMs = Math.max(1000, Math.min(readTimeoutMs, 60_000));
        this.maxConcurrent = Math.max(1, Math.min(maxConcurrent, 8));
        this.allowLoopbackHttp = allowLoopbackHttp;

        if (this.enabled && !this.baseUrl.isEmpty()) {
            URI uri = URI.create(this.baseUrl);
            String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase();
            String host = uri.getHost() == null ? "" : uri.getHost().toLowerCase();
            boolean loopback = "127.0.0.1".equals(host) || "localhost".equals(host) || "::1".equals(host);
            if ("http".equals(scheme) && !(allowLoopbackHttp && loopback)) {
                throw new IllegalStateException("ML_SERVICE_URL must use HTTPS for non-loopback hosts.");
            }
            if (!"https".equals(scheme) && !"http".equals(scheme)) {
                throw new IllegalStateException("ML_SERVICE_URL must use https:// (or loopback http:// when explicitly allowed).");
            }
        }
    }

    public boolean isConfiguredAndEnabled() {
        return enabled && !baseUrl.isEmpty() && internalSecret.getBytes(java.nio.charset.StandardCharsets.UTF_8).length >= 32;
    }

    public boolean isEnabled() { return enabled; }
    public String getBaseUrl() { return baseUrl; }
    public String getInternalSecret() { return internalSecret; }
    public int getConnectTimeoutMs() { return connectTimeoutMs; }
    public int getReadTimeoutMs() { return readTimeoutMs; }
    public int getMaxConcurrent() { return maxConcurrent; }
    public boolean isAllowLoopbackHttp() { return allowLoopbackHttp; }
}
