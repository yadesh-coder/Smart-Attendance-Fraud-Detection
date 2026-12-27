package com.smartattendance.fraud.service;

import com.smartattendance.fraud.dto.EvaluateFraudRequest;
import com.smartattendance.fraud.dto.FraudAssessmentResponse;
import com.smartattendance.fraud.dto.TriggeredRuleDto;
import com.smartattendance.fraud.entity.FraudAssessmentEntity;
import com.smartattendance.fraud.entity.TriggeredRuleEntity;
import com.smartattendance.fraud.exception.FraudException;
import com.smartattendance.fraud.repository.FraudAssessmentRepository;
import com.smartattendance.fraud.repository.TriggeredRuleRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;

@Service
public class FraudAssessmentService {

    private static final Logger log = LoggerFactory.getLogger(FraudAssessmentService.class);

    private final FraudAssessmentRepository assessmentRepository;
    private final TriggeredRuleRepository triggeredRuleRepository;
    private final FraudRuleEngine ruleEngine;
    private final MlServiceClient mlServiceClient;

    public FraudAssessmentService(FraudAssessmentRepository assessmentRepository,
                                  TriggeredRuleRepository triggeredRuleRepository,
                                  FraudRuleEngine ruleEngine) {
        this(assessmentRepository, triggeredRuleRepository, ruleEngine, null);
    }

    @Autowired
    public FraudAssessmentService(FraudAssessmentRepository assessmentRepository,
                                  TriggeredRuleRepository triggeredRuleRepository,
                                  FraudRuleEngine ruleEngine,
                                  MlServiceClient mlServiceClient) {
        this.assessmentRepository = assessmentRepository;
        this.triggeredRuleRepository = triggeredRuleRepository;
        this.ruleEngine = ruleEngine;
        this.mlServiceClient = mlServiceClient;
    }

    @Transactional
    public FraudAssessmentResponse evaluateFraud(EvaluateFraudRequest request) {
        return evaluateFraud(request, null);
    }

    @Transactional
    public FraudAssessmentResponse evaluateFraud(EvaluateFraudRequest request, String bearerToken) {
        if (request.getAttemptId() == null || request.getAttemptId().isBlank()) {
            throw new FraudException("Attempt ID is required for fraud evaluation.", HttpStatus.BAD_REQUEST);
        }

        FraudRuleEngine.EvaluationResult evalResult = ruleEngine.evaluate(
                request.getQrStatus(),
                request.getFaceStatus(),
                request.getDeviceStatus(),
                request.getLocationStatus()
        );

        String finalRiskLevel = evalResult.getRiskLevel();
        String finalDecision = evalResult.getDecision();
        List<TriggeredRuleDto> finalRules = new ArrayList<>(evalResult.getTriggeredRules());
        Double mlAnomalyScore = null;
        String mlAnomalyLabel = null;

        boolean signalsComplete = !"PENDING".equalsIgnoreCase(finalDecision);
        if (signalsComplete && mlServiceClient != null) {
            Map<String, Object> features = buildMlFeatureMap(request, finalRiskLevel, finalRules.size());
            Optional<MlServiceClient.MlPrediction> mlPrediction =
                    mlServiceClient.predict(request.getAttemptId(), features, bearerToken);

            if (mlPrediction.isPresent()) {
                mlAnomalyScore = mlPrediction.get().anomalyScore();
                mlAnomalyLabel = mlPrediction.get().anomalyLabel();

                if ("ANOMALOUS".equalsIgnoreCase(mlAnomalyLabel)) {
                    if ("CRITICAL".equalsIgnoreCase(finalRiskLevel) || "REJECTED".equalsIgnoreCase(finalDecision)) {
                        // Critical rule rejections always remain REJECTED/CRITICAL.
                    } else if ("SAFE".equalsIgnoreCase(finalDecision)) {
                        finalDecision = "SUSPICIOUS";
                        finalRiskLevel = "HIGH";
                        finalRules.add(new TriggeredRuleDto(
                                "R9_ML_ANOMALY_DETECTED",
                                "IsolationForest anomaly detection flagged an unusual multi-signal attendance pattern (score: " + mlAnomalyScore + ").",
                                "WARNING"
                        ));
                    } else {
                        finalRules.add(new TriggeredRuleDto(
                                "R9_ML_ANOMALY_DETECTED",
                                "IsolationForest anomaly detection corroborated suspicious multi-signal pattern (score: " + mlAnomalyScore + ").",
                                "WARNING"
                        ));
                    }
                }
            } else {
                log.warn("ML prediction unavailable for attemptId={}; retaining deterministic rule result (decision={}, riskLevel={}) with null ML anomaly fields.",
                        request.getAttemptId(), finalDecision, finalRiskLevel);
            }
        }

        FraudAssessmentEntity entity = assessmentRepository.findByAttemptId(request.getAttemptId())
                .orElseGet(() -> {
                    FraudAssessmentEntity newEntity = new FraudAssessmentEntity();
                    newEntity.setAssessmentId("FRAUD_" + UUID.randomUUID().toString().replace("-", "").substring(0, 12).toUpperCase());
                    newEntity.setAttemptId(request.getAttemptId());
                    return newEntity;
                });

        entity.setSessionId(request.getSessionId());
        entity.setStudentUserId(request.getStudentUserId());
        entity.setQrStatus(request.getQrStatus());
        entity.setFaceStatus(request.getFaceStatus());
        entity.setDeviceStatus(request.getDeviceStatus());
        entity.setLocationStatus(request.getLocationStatus());
        entity.setRiskLevel(finalRiskLevel);
        entity.setDecision(finalDecision);
        entity.setMlAnomalyScore(mlAnomalyScore);
        entity.setMlAnomalyLabel(mlAnomalyLabel);

        FraudAssessmentEntity saved = assessmentRepository.save(entity);

        // Update triggered rules
        triggeredRuleRepository.deleteByAssessmentId(saved.getAssessmentId());
        List<TriggeredRuleEntity> ruleEntities = finalRules.stream()
                .map(r -> new TriggeredRuleEntity(saved.getAssessmentId(), r.getRuleCode(), r.getRuleDescription(), r.getSeverity()))
                .collect(Collectors.toList());
        triggeredRuleRepository.saveAll(ruleEntities);

        FraudAssessmentResponse response = new FraudAssessmentResponse(
                saved.getAssessmentId(),
                saved.getAttemptId(),
                saved.getSessionId(),
                saved.getStudentUserId(),
                saved.getQrStatus(),
                saved.getFaceStatus(),
                saved.getDeviceStatus(),
                saved.getLocationStatus(),
                saved.getRiskLevel(),
                saved.getDecision(),
                finalRules,
                saved.getCreatedAt()
        );
        response.setMlAnomalyScore(mlAnomalyScore);
        response.setMlAnomalyLabel(mlAnomalyLabel);
        return response;
    }

    private Map<String, Object> buildMlFeatureMap(EvaluateFraudRequest request, String deterministicRiskLevel, int ruleCount) {
        ZonedDateTime nowIst = ZonedDateTime.now(ZoneId.of("Asia/Kolkata"));
        String qr = request.getQrStatus();
        String face = request.getFaceStatus();
        String dev = request.getDeviceStatus();
        String loc = request.getLocationStatus();

        boolean devRecognized = "DEVICE_RECOGNIZED".equalsIgnoreCase(dev) || "DEVICE_VALID".equalsIgnoreCase(dev);
        boolean devChanged = "NEW_DEVICE".equalsIgnoreCase(dev) || "DEVICE_MISMATCH".equalsIgnoreCase(dev) || "NOT_ENROLLED".equalsIgnoreCase(dev);

        Map<String, Object> features = new LinkedHashMap<>();
        features.put("qr_valid", "QR_VALID".equalsIgnoreCase(qr) ? 1 : 0);
        features.put("face_valid", "FACE_MATCH".equalsIgnoreCase(face) ? 1 : 0);
        features.put("device_valid", devRecognized ? 1 : 0);
        features.put("location_valid", "LOCATION_VALID".equalsIgnoreCase(loc) ? 1 : 0);
        features.put("device_known", devRecognized ? 1 : 0);
        features.put("device_change_indicator", devChanged ? 1 : 0);
        features.put("attendance_hour", nowIst.getHour());
        features.put("attendance_day_of_week", nowIst.getDayOfWeek().getValue()); // ISO 1=Mon..7=Sun, matching ml-service FeatureService.isoweekday()
        features.put("fraud_rule_count", ruleCount);
        features.put("deterministic_risk_level", deterministicRiskLevel != null ? deterministicRiskLevel : "LOW");
        return features;
    }

    @Transactional(readOnly = true)
    public FraudAssessmentResponse getAssessmentByAttemptId(String attemptId) {
        FraudAssessmentEntity entity = assessmentRepository.findByAttemptId(attemptId)
                .orElseThrow(() -> new FraudException("Fraud assessment not found for attemptId: " + attemptId, HttpStatus.NOT_FOUND));

        return mapToResponse(entity);
    }

    @Transactional(readOnly = true)
    public List<FraudAssessmentResponse> getAssessmentsByStudentUserId(Long studentUserId) {
        return mapToResponseList(assessmentRepository.findByStudentUserId(studentUserId));
    }

    @Transactional(readOnly = true)
    public List<FraudAssessmentResponse> getAssessmentsBySessionId(String sessionId) {
        return mapToResponseList(assessmentRepository.findBySessionId(sessionId));
    }

    private List<FraudAssessmentResponse> mapToResponseList(List<FraudAssessmentEntity> entities) {
        if (entities == null || entities.isEmpty()) {
            return new ArrayList<>();
        }
        List<String> assessmentIds = entities.stream()
                .map(FraudAssessmentEntity::getAssessmentId)
                .filter(id -> id != null && !id.isBlank())
                .distinct()
                .collect(Collectors.toList());
        Map<String, List<TriggeredRuleDto>> rulesByAssessment = new LinkedHashMap<>();
        if (!assessmentIds.isEmpty()) {
            for (TriggeredRuleEntity r : triggeredRuleRepository.findByAssessmentIdIn(assessmentIds)) {
                rulesByAssessment
                        .computeIfAbsent(r.getAssessmentId(), k -> new ArrayList<>())
                        .add(new TriggeredRuleDto(r.getRuleCode(), r.getRuleDescription(), r.getSeverity()));
            }
        }
        return entities.stream().map(entity -> {
            FraudAssessmentResponse resp = new FraudAssessmentResponse(
                    entity.getAssessmentId(),
                    entity.getAttemptId(),
                    entity.getSessionId(),
                    entity.getStudentUserId(),
                    entity.getQrStatus(),
                    entity.getFaceStatus(),
                    entity.getDeviceStatus(),
                    entity.getLocationStatus(),
                    entity.getRiskLevel(),
                    entity.getDecision(),
                    rulesByAssessment.getOrDefault(entity.getAssessmentId(), List.of()),
                    entity.getCreatedAt()
            );
            resp.setMlAnomalyScore(entity.getMlAnomalyScore());
            resp.setMlAnomalyLabel(entity.getMlAnomalyLabel());
            return resp;
        }).collect(Collectors.toList());
    }

    private FraudAssessmentResponse mapToResponse(FraudAssessmentEntity entity) {
        List<TriggeredRuleEntity> rules = triggeredRuleRepository.findByAssessmentId(entity.getAssessmentId());
        List<TriggeredRuleDto> ruleDtos = rules.stream()
                .map(r -> new TriggeredRuleDto(r.getRuleCode(), r.getRuleDescription(), r.getSeverity()))
                .collect(Collectors.toList());

        FraudAssessmentResponse resp = new FraudAssessmentResponse(
                entity.getAssessmentId(),
                entity.getAttemptId(),
                entity.getSessionId(),
                entity.getStudentUserId(),
                entity.getQrStatus(),
                entity.getFaceStatus(),
                entity.getDeviceStatus(),
                entity.getLocationStatus(),
                entity.getRiskLevel(),
                entity.getDecision(),
                ruleDtos,
                entity.getCreatedAt()
        );
        resp.setMlAnomalyScore(entity.getMlAnomalyScore());
        resp.setMlAnomalyLabel(entity.getMlAnomalyLabel());
        return resp;
    }
}
