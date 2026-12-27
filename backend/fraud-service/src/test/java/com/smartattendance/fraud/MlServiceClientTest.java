package com.smartattendance.fraud;

import com.smartattendance.fraud.service.MlServiceClient;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestTemplate;

import java.net.SocketTimeoutException;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.*;

class MlServiceClientTest {

    @Test
    void returnsValidPredictionWhenLoadedAndFinite() {
        MlServiceClient client = new MlServiceClient("http://localhost:8090/api/ml", 2000, 5000, 1, 10L);
        RestTemplate rt = (RestTemplate) ReflectionTestUtils.getField(client, "restTemplate");
        MockRestServiceServer server = MockRestServiceServer.createServer(rt);

        server.expect(requestTo("http://localhost:8090/api/ml/predict"))
                .andExpect(method(HttpMethod.POST))
                .andRespond(withSuccess("{\"modelStatus\":\"LOADED\",\"anomalyLabel\":\"ANOMALOUS\",\"anomalyScore\":-0.15}", MediaType.APPLICATION_JSON));

        Optional<MlServiceClient.MlPrediction> res = client.predict("ATT_1", Map.of("qr_valid", 1), "Bearer test");
        assertTrue(res.isPresent());
        assertEquals("ANOMALOUS", res.get().anomalyLabel());
        assertEquals(-0.15, res.get().anomalyScore(), 1e-6);
        server.verify();
    }

    @Test
    void retriesOnceOnTransientTimeoutOr503AndSucceeds() {
        MlServiceClient client = new MlServiceClient("http://localhost:8090/api/ml", 2000, 5000, 1, 5L);
        RestTemplate rt = (RestTemplate) ReflectionTestUtils.getField(client, "restTemplate");
        MockRestServiceServer server = MockRestServiceServer.createServer(rt);

        server.expect(requestTo("http://localhost:8090/api/ml/predict"))
                .andRespond(withException(new SocketTimeoutException("Read timed out")));
        server.expect(requestTo("http://localhost:8090/api/ml/predict"))
                .andRespond(withSuccess("{\"modelStatus\":\"LOADED\",\"anomalyLabel\":\"NORMAL\",\"anomalyScore\":0.18}", MediaType.APPLICATION_JSON));

        Optional<MlServiceClient.MlPrediction> res = client.predict("ATT_RETRY_1", Map.of("qr_valid", 1), null);
        assertTrue(res.isPresent());
        assertEquals("NORMAL", res.get().anomalyLabel());
        server.verify();

        server.reset();
        server.expect(requestTo("http://localhost:8090/api/ml/predict"))
                .andRespond(withStatus(HttpStatus.SERVICE_UNAVAILABLE));
        server.expect(requestTo("http://localhost:8090/api/ml/predict"))
                .andRespond(withSuccess("{\"modelStatus\":\"LOADED\",\"anomalyLabel\":\"ANOMALOUS\",\"anomalyScore\":-0.22}", MediaType.APPLICATION_JSON));

        Optional<MlServiceClient.MlPrediction> res503 = client.predict("ATT_RETRY_2", Map.of("qr_valid", 0), null);
        assertTrue(res503.isPresent());
        assertEquals("ANOMALOUS", res503.get().anomalyLabel());
        server.verify();
    }

    @Test
    void doesNotRetryClientErrorsAndReturnsEmptyOnUnusableResponses() {
        MlServiceClient client = new MlServiceClient("http://localhost:8090/api/ml", 2000, 5000, 2, 5L);
        RestTemplate rt = (RestTemplate) ReflectionTestUtils.getField(client, "restTemplate");
        MockRestServiceServer server = MockRestServiceServer.createServer(rt);

        server.expect(requestTo("http://localhost:8090/api/ml/predict"))
                .andRespond(withStatus(HttpStatus.BAD_REQUEST));
        assertTrue(client.predict("ATT_400", Map.of(), null).isEmpty());
        server.verify();

        server.reset();
        server.expect(requestTo("http://localhost:8090/api/ml/predict"))
                .andRespond(withSuccess("{\"modelStatus\":\"NOT_FOUND\",\"anomalyLabel\":\"ANOMALOUS\",\"anomalyScore\":-0.2}", MediaType.APPLICATION_JSON));
        assertTrue(client.predict("ATT_2", Map.of(), null).isEmpty());

        server.reset();
        server.expect(requestTo("http://localhost:8090/api/ml/predict"))
                .andRespond(withSuccess("{\"modelStatus\":\"LOADED\",\"anomalyLabel\":\"UNKNOWN\",\"anomalyScore\":0.1}", MediaType.APPLICATION_JSON));
        assertTrue(client.predict("ATT_3", Map.of(), null).isEmpty());

        server.reset();
        server.expect(requestTo("http://localhost:8090/api/ml/predict"))
                .andRespond(withServerError());
        assertTrue(client.predict("ATT_4", Map.of(), null).isEmpty());
    }
}
