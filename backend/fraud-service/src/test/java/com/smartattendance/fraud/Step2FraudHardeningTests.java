package com.smartattendance.fraud;

import com.smartattendance.fraud.dto.FraudAssessmentResponse;
import com.smartattendance.fraud.entity.FraudAssessmentEntity;
import com.smartattendance.fraud.entity.TriggeredRuleEntity;
import com.smartattendance.fraud.repository.FraudAssessmentRepository;
import com.smartattendance.fraud.repository.TriggeredRuleRepository;
import com.smartattendance.fraud.service.FraudAssessmentService;
import com.smartattendance.fraud.service.FraudRuleEngine;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

class Step2FraudHardeningTests {

    @Test
    void getAssessmentsBySessionBatchesTriggeredRules() {
        FraudAssessmentRepository assessRepo = mock(FraudAssessmentRepository.class);
        TriggeredRuleRepository ruleRepo = mock(TriggeredRuleRepository.class);
        FraudRuleEngine engine = new FraudRuleEngine();
        FraudAssessmentService service = new FraudAssessmentService(assessRepo, ruleRepo, engine);

        FraudAssessmentEntity e1 = new FraudAssessmentEntity("FA1", "A1", "S1", 10L, "QR_VALID", "FACE_MATCH", "DEVICE_VALID", "LOCATION_VALID", "LOW", "SAFE");
        FraudAssessmentEntity e2 = new FraudAssessmentEntity("FA2", "A2", "S1", 11L, "QR_VALID", "FACE_MATCH", "NOT_ENROLLED", "LOCATION_VALID", "HIGH", "SUSPICIOUS");
        when(assessRepo.findBySessionId("S1")).thenReturn(List.of(e1, e2));
        when(ruleRepo.findByAssessmentIdIn(anyCollection())).thenReturn(List.of(
                new TriggeredRuleEntity("FA2", "R_DEV", "Device not enrolled", "WARNING")
        ));

        List<FraudAssessmentResponse> out = service.getAssessmentsBySessionId("S1");
        assertEquals(2, out.size());
        assertEquals(0, out.get(0).getTriggeredRules().size());
        assertEquals(1, out.get(1).getTriggeredRules().size());
        verify(ruleRepo, times(1)).findByAssessmentIdIn(anyCollection());
        verify(ruleRepo, never()).findByAssessmentId(anyString());
    }

    @Test
    void buildMlFeatureMapMatchesPythonDeviceEncoding() {
        FraudAssessmentService service = new FraudAssessmentService(mock(FraudAssessmentRepository.class), mock(TriggeredRuleRepository.class), new FraudRuleEngine());

        var reqValid = new com.smartattendance.fraud.dto.EvaluateFraudRequest();
        reqValid.setQrStatus("QR_VALID");
        reqValid.setFaceStatus("FACE_MATCH");
        reqValid.setDeviceStatus("DEVICE_VALID");
        reqValid.setLocationStatus("LOCATION_VALID");
        @SuppressWarnings("unchecked")
        Map<String, Object> fValid = ReflectionTestUtils.invokeMethod(service, "buildMlFeatureMap", reqValid, "LOW", 0);
        assertEquals(1, fValid.get("device_known"));
        assertEquals(0, fValid.get("device_change_indicator"));

        var reqNotEnrolled = new com.smartattendance.fraud.dto.EvaluateFraudRequest();
        reqNotEnrolled.setDeviceStatus("NOT_ENROLLED");
        @SuppressWarnings("unchecked")
        Map<String, Object> fNot = ReflectionTestUtils.invokeMethod(service, "buildMlFeatureMap", reqNotEnrolled, "HIGH", 1);
        assertEquals(0, fNot.get("device_known"));
        assertEquals(1, fNot.get("device_change_indicator"));
    }
}
