package com.smartattendance.cloud.face;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.Locale;

/**
 * Configuration for the stateless remote cloud-ml inference service.
 * Enforces HTTPS for remote hosts and rejects unexpected URI components (userinfo,
 * query, fragment, non-root path). Plain HTTP is permitted ONLY when explicitly opted in:
 * - Loopback hosts (127.0.0.1, localhost, ::1) via ML_ALLOW_LOOPBACK_HTTP=true
 * - Exact Railway WireGuard-encrypted private host (*.railway.internal) and port
 *   via ML_ALLOW_RAILWAY_PRIVATE_HTTP=true + ML_ALLOWED_PRIVATE_HOST + ML_ALLOWED_PRIVATE_PORT.
 */
@Component
public class MlClientProperties {

    private final boolean enabled;
    private final String baseUrl;
    private final String internalSecret;
    private final int connectTimeoutMs;
    private final int readTimeoutMs;
    private final int readyTimeoutMs;
    private final int predictTimeoutMs;
    private final int maxConcurrent;
    private final boolean allowLoopbackHttp;
    private final boolean allowRailwayPrivateHttp;
    private final String allowedPrivateHost;
    private final int allowedPrivatePort;

    public MlClientProperties(
            boolean enabled,
            String baseUrl,
            String internalSecret,
            int connectTimeoutMs,
            int readTimeoutMs,
            int maxConcurrent,
            boolean allowLoopbackHttp
    ) {
        this(enabled, baseUrl, internalSecret, connectTimeoutMs, readTimeoutMs, maxConcurrent,
                allowLoopbackHttp, false, "", 8090);
    }

    public MlClientProperties(
            boolean enabled,
            String baseUrl,
            String internalSecret,
            int connectTimeoutMs,
            int readTimeoutMs,
            int maxConcurrent,
            boolean allowLoopbackHttp,
            boolean allowRailwayPrivateHttp,
            String allowedPrivateHost,
            int allowedPrivatePort
    ) {
        this(enabled, baseUrl, internalSecret, connectTimeoutMs, readTimeoutMs, 4000, 8000,
                maxConcurrent, allowLoopbackHttp, allowRailwayPrivateHttp, allowedPrivateHost, allowedPrivatePort);
    }

    @org.springframework.beans.factory.annotation.Autowired
    public MlClientProperties(
            @Value("${cloud.ml.enabled:false}") boolean enabled,
            @Value("${cloud.ml.url:}") String baseUrl,
            @Value("${cloud.ml.internal-secret:}") String internalSecret,
            @Value("${cloud.ml.connect-timeout-ms:3000}") int connectTimeoutMs,
            @Value("${cloud.ml.read-timeout-ms:15000}") int readTimeoutMs,
            @Value("${cloud.ml.ready-timeout-ms:4000}") int readyTimeoutMs,
            @Value("${cloud.ml.predict-timeout-ms:8000}") int predictTimeoutMs,
            @Value("${cloud.ml.max-concurrent-requests:2}") int maxConcurrent,
            @Value("${cloud.ml.allow-loopback-http:false}") boolean allowLoopbackHttp,
            @Value("${cloud.ml.allow-railway-private-http:false}") boolean allowRailwayPrivateHttp,
            @Value("${cloud.ml.allowed-private-host:}") String allowedPrivateHost,
            @Value("${cloud.ml.allowed-private-port:8090}") int allowedPrivatePort
    ) {
        this.enabled = enabled;
        this.baseUrl = baseUrl == null ? "" : baseUrl.trim().replaceAll("/+$", "");
        this.internalSecret = internalSecret == null ? "" : internalSecret;
        this.connectTimeoutMs = Math.max(500, Math.min(connectTimeoutMs, 15_000));
        this.readTimeoutMs = Math.max(1000, Math.min(readTimeoutMs, 60_000));
        this.readyTimeoutMs = Math.max(500, Math.min(readyTimeoutMs, 20_000));
        this.predictTimeoutMs = Math.max(1000, Math.min(predictTimeoutMs, 30_000));
        this.maxConcurrent = Math.max(1, Math.min(maxConcurrent, 8));
        this.allowLoopbackHttp = allowLoopbackHttp;
        this.allowRailwayPrivateHttp = allowRailwayPrivateHttp;
        this.allowedPrivateHost = allowedPrivateHost == null ? "" : allowedPrivateHost.trim().toLowerCase(Locale.ROOT);
        this.allowedPrivatePort = allowedPrivatePort;

        if (this.enabled && !this.baseUrl.isEmpty()) {
            validateBaseUrl();
        }
    }

    private void validateBaseUrl() {
        URI uri;
        try {
            uri = URI.create(this.baseUrl);
        } catch (IllegalArgumentException ex) {
            throw new IllegalStateException("ML_SERVICE_URL is malformed.");
        }
        String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase(Locale.ROOT);
        String host = uri.getHost() == null ? "" : uri.getHost().toLowerCase(Locale.ROOT);
        if (host.isEmpty()) {
            throw new IllegalStateException("ML_SERVICE_URL must include a valid hostname.");
        }
        if (uri.getRawUserInfo() != null) {
            throw new IllegalStateException("ML_SERVICE_URL must not contain userinfo credentials.");
        }
        if (uri.getRawQuery() != null || uri.getRawFragment() != null) {
            throw new IllegalStateException("ML_SERVICE_URL must not contain query parameters or fragments.");
        }
        String path = uri.getRawPath();
        if (path != null && !path.isEmpty() && !"/".equals(path)) {
            throw new IllegalStateException("ML_SERVICE_URL must not contain a non-root path.");
        }
        if (!"https".equals(scheme) && !"http".equals(scheme)) {
            throw new IllegalStateException("ML_SERVICE_URL must use https:// (or explicitly approved loopback / Railway private http://).");
        }
        if ("http".equals(scheme)) {
            boolean loopback = "127.0.0.1".equals(host) || "localhost".equals(host) || "::1".equals(host) || "[::1]".equals(host);
            if (allowLoopbackHttp && loopback) {
                return;
            }
            if (isApprovedRailwayPrivateTarget(host, uri.getPort())) {
                return;
            }
            throw new IllegalStateException(
                    "ML_SERVICE_URL must use HTTPS for non-loopback hosts unless exact Railway private networking is explicitly enabled."
            );
        }
    }

    private boolean isApprovedRailwayPrivateTarget(String host, int explicitPort) {
        if (!allowRailwayPrivateHttp) return false;
        if (allowedPrivateHost.isEmpty() || !allowedPrivateHost.endsWith(".railway.internal")) return false;
        if (allowedPrivatePort < 1 || allowedPrivatePort > 65535) return false;
        int effectivePort = explicitPort == -1 ? 80 : explicitPort;
        return host.equals(allowedPrivateHost)
                && host.endsWith(".railway.internal")
                && effectivePort == allowedPrivatePort;
    }

    public boolean isConfiguredAndEnabled() {
        return enabled && !baseUrl.isEmpty() && internalSecret.getBytes(StandardCharsets.UTF_8).length >= 32;
    }

    public boolean isEnabled() { return enabled; }
    public String getBaseUrl() { return baseUrl; }
    public String getInternalSecret() { return internalSecret; }
    public int getConnectTimeoutMs() { return connectTimeoutMs; }
    public int getReadTimeoutMs() { return readTimeoutMs; }
    public int getReadyTimeoutMs() { return readyTimeoutMs; }
    public int getPredictTimeoutMs() { return predictTimeoutMs; }
    public int getMaxConcurrent() { return maxConcurrent; }
    public boolean isAllowLoopbackHttp() { return allowLoopbackHttp; }
    public boolean isAllowRailwayPrivateHttp() { return allowRailwayPrivateHttp; }
    public String getAllowedPrivateHost() { return allowedPrivateHost; }
    public int getAllowedPrivatePort() { return allowedPrivatePort; }
}
