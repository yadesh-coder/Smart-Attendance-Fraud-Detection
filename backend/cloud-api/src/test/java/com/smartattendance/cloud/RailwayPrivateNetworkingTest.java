package com.smartattendance.cloud;

import com.smartattendance.cloud.face.MlClient;
import com.smartattendance.cloud.face.MlClientProperties;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;

import java.net.InetSocketAddress;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.*;

class RailwayPrivateNetworkingTest {

    private static final String SECRET = "0123456789abcdef0123456789abcdef";

    @Test
    void allowsExactConfiguredRailwayPrivateHostAndPortWhenExplicitlyEnabled() {
        MlClientProperties props = new MlClientProperties(
                true, "http://cloud-ml.railway.internal:8090", SECRET,
                3000, 15000, 2, false, true, "cloud-ml.railway.internal", 8090
        );
        assertTrue(props.isConfiguredAndEnabled());
        assertEquals("http://cloud-ml.railway.internal:8090", props.getBaseUrl());
        assertTrue(props.isAllowRailwayPrivateHttp());

        // Case-insensitive host normalization + trailing slash stripped
        MlClientProperties propsUpper = new MlClientProperties(
                true, "http://CLOUD-ML.RAILWAY.INTERNAL:8090/", SECRET,
                3000, 15000, 2, false, true, "cloud-ml.railway.internal", 8090
        );
        assertTrue(propsUpper.isConfiguredAndEnabled());
    }

    @Test
    void preservesHttpsAndLoopbackHttpModes() {
        MlClientProperties https = new MlClientProperties(
                true, "https://ml.example.com", SECRET,
                3000, 15000, 2, false, false, "", 8090
        );
        assertTrue(https.isConfiguredAndEnabled());

        MlClientProperties loopback = new MlClientProperties(
                true, "http://127.0.0.1:18000", SECRET,
                3000, 15000, 2, true, false, "", 8090
        );
        assertTrue(loopback.isConfiguredAndEnabled());

        MlClientProperties loopbackV6 = new MlClientProperties(
                true, "http://[::1]:8090", SECRET,
                3000, 15000, 2, true, false, "", 8090
        );
        assertTrue(loopbackV6.isConfiguredAndEnabled());
    }

    @Test
    void rejectsRailwayPrivateHttpByDefaultAndRejectsAllUnauthorizedOrMalformedUrls() {
        // Default disabled: Railway private HTTP MUST be rejected
        assertThrows(IllegalStateException.class, () -> new MlClientProperties(
                true, "http://cloud-ml.railway.internal:8090", SECRET,
                3000, 15000, 2, false, false, "cloud-ml.railway.internal", 8090
        ));

        // Arbitrary public HTTP rejected even when Railway opt-in is enabled
        assertThrows(IllegalStateException.class, () -> new MlClientProperties(
                true, "http://evil.example.com:8090", SECRET,
                3000, 15000, 2, false, true, "cloud-ml.railway.internal", 8090
        ));

        // Different .railway.internal host rejected
        assertThrows(IllegalStateException.class, () -> new MlClientProperties(
                true, "http://other-svc.railway.internal:8090", SECRET,
                3000, 15000, 2, false, true, "cloud-ml.railway.internal", 8090
        ));

        // Lookalike suffix rejected
        assertThrows(IllegalStateException.class, () -> new MlClientProperties(
                true, "http://cloud-ml.railway.internal.evil.com:8090", SECRET,
                3000, 15000, 2, false, true, "cloud-ml.railway.internal.evil.com", 8090
        ));

        // Wrong port rejected
        assertThrows(IllegalStateException.class, () -> new MlClientProperties(
                true, "http://cloud-ml.railway.internal:9999", SECRET,
                3000, 15000, 2, false, true, "cloud-ml.railway.internal", 8090
        ));

        // Missing port (defaults to 80 != 8090) rejected
        assertThrows(IllegalStateException.class, () -> new MlClientProperties(
                true, "http://cloud-ml.railway.internal", SECRET,
                3000, 15000, 2, false, true, "cloud-ml.railway.internal", 8090
        ));

        // Non-root path rejected
        assertThrows(IllegalStateException.class, () -> new MlClientProperties(
                true, "http://cloud-ml.railway.internal:8090/extra", SECRET,
                3000, 15000, 2, false, true, "cloud-ml.railway.internal", 8090
        ));

        // Userinfo rejected
        assertThrows(IllegalStateException.class, () -> new MlClientProperties(
                true, "http://user:pass@cloud-ml.railway.internal:8090", SECRET,
                3000, 15000, 2, false, true, "cloud-ml.railway.internal", 8090
        ));

        // Query string & fragment rejected
        assertThrows(IllegalStateException.class, () -> new MlClientProperties(
                true, "http://cloud-ml.railway.internal:8090?x=1", SECRET,
                3000, 15000, 2, false, true, "cloud-ml.railway.internal", 8090
        ));
        assertThrows(IllegalStateException.class, () -> new MlClientProperties(
                true, "http://cloud-ml.railway.internal:8090#frag", SECRET,
                3000, 15000, 2, false, true, "cloud-ml.railway.internal", 8090
        ));

        // Non-HTTP(S) scheme rejected
        assertThrows(IllegalStateException.class, () -> new MlClientProperties(
                true, "ftp://cloud-ml.railway.internal:8090", SECRET,
                3000, 15000, 2, false, true, "cloud-ml.railway.internal", 8090
        ));

        // Missing internal secret fails closed in isConfiguredAndEnabled()
        MlClientProperties weakSecret = new MlClientProperties(
                true, "http://cloud-ml.railway.internal:8090", "too-short",
                3000, 15000, 2, false, true, "cloud-ml.railway.internal", 8090
        );
        assertFalse(weakSecret.isConfiguredAndEnabled());
    }

    @Test
    void mlClientNeverFollowsRedirectsAndNeverForwardsInternalSecret() throws Exception {
        AtomicBoolean targetHit = new AtomicBoolean(false);
        HttpServer target = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        target.createContext("/", ex -> {
            targetHit.set(true);
            ex.sendResponseHeaders(200, -1);
            ex.close();
        });
        target.start();
        int targetPort = target.getAddress().getPort();

        HttpServer redirector = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        redirector.createContext("/api/ml/predict", ex -> {
            ex.getResponseHeaders().add("Location", "http://127.0.0.1:" + targetPort + "/steal");
            ex.sendResponseHeaders(302, -1);
            ex.close();
        });
        redirector.start();
        int redirPort = redirector.getAddress().getPort();

        try {
            MlClientProperties props = new MlClientProperties(
                    true, "http://127.0.0.1:" + redirPort, SECRET,
                    2000, 3000, 2, true, false, "", 8090
            );
            MlClient client = new MlClient(props);
            MlClient.PredictResult res = client.predictAnomaly(Map.of("qr_valid", 1));
            assertFalse(res.available(), "302 redirect must be rejected as unavailable");
            assertFalse(targetHit.get(), "MlClient must NEVER follow redirects or forward X-Service-Secret");
        } finally {
            redirector.stop(0);
            target.stop(0);
        }
    }
}
