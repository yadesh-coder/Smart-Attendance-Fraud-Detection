package com.smartattendance.attendance.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.*;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestTemplate;

import java.util.Map;

@Component
public class FraudServiceClient {

    private static final Logger log = LoggerFactory.getLogger(FraudServiceClient.class);

    private final RestTemplate restTemplate;
    private final String fraudServiceUrl;
    private final String internalServiceSecret;

    public FraudServiceClient(
            @Value("${fraud.service.url:http://localhost:8081/api/fraud}") String fraudServiceUrl,
            @Value("${internal.service.secret:}") String internalServiceSecret) {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(5000);
        factory.setReadTimeout(12000);
        this.restTemplate = new RestTemplate(factory);
        this.fraudServiceUrl = fraudServiceUrl;
        this.internalServiceSecret = internalServiceSecret;
    }

    @SuppressWarnings("unchecked")
    public Map<String, Object> evaluateFraud(Map<String, Object> requestPayload, String bearerToken) {
        if (internalServiceSecret == null || internalServiceSecret.isBlank()) {
            log.warn("INTERNAL_SERVICE_SECRET is not configured in attendance-service; cannot call fraud /evaluate");
            return Map.of("decision", "PENDING", "riskLevel", "MEDIUM", "serviceUnavailable", true);
        }
        try {
            HttpHeaders headers = new HttpHeaders();
            headers.setContentType(MediaType.APPLICATION_JSON);
            headers.set("X-Service-Auth", internalServiceSecret);
            if (bearerToken != null && !bearerToken.isBlank()) {
                headers.set("Authorization", bearerToken.startsWith("Bearer ") ? bearerToken : "Bearer " + bearerToken);
            }

            HttpEntity<Map<String, Object>> entity = new HttpEntity<>(requestPayload, headers);
            ResponseEntity<Map> response = restTemplate.exchange(
                    fraudServiceUrl + "/evaluate",
                    HttpMethod.POST,
                    entity,
                    Map.class
            );

            if (response.getStatusCode().is2xxSuccessful() && response.getBody() != null) {
                return (Map<String, Object>) response.getBody();
            }
            log.warn("Fraud service returned non-2xx status {} during evaluateFraud", response.getStatusCode());
        } catch (Exception e) {
            log.warn("Fraud service evaluateFraud call failed ({}: {}); returning PENDING fallback", e.getClass().getSimpleName(), e.getMessage());
        }
        return Map.of("decision", "PENDING", "riskLevel", "MEDIUM", "serviceUnavailable", true);
    }
}
