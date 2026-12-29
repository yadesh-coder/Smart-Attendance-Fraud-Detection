package com.smartattendance.cloud.fraud;

import com.smartattendance.cloud.common.TimeUtils;
import com.smartattendance.cloud.face.MlClient;
import com.smartattendance.cloud.face.MlClient.PredictResult;
import com.smartattendance.cloud.fraud.FraudRepository.ContextualFeatures;
import com.smartattendance.cloud.fraud.FraudRuleEngine.EvaluationResult;
import com.smartattendance.cloud.fraud.FraudRuleEngine.TriggeredRule;
import com.smartattendance.cloud.student.VerificationProviders.FraudDecisionResult;
import com.smartattendance.cloud.student.VerificationProviders.FraudEvaluationInput;
import com.smartattendance.cloud.student.VerificationProviders.FraudEvaluationProvider;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.*;

/**
 * Production FraudEvaluationProvider porting FraudAssessmentService semantics:
 * - Evaluates deterministic R1–R8 rules first (zero external deps).
 * - Invokes optional stateless IsolationForest ML scoring OUTSIDE DB transactions.
 * - Escalates SAFE -> SUSPICIOUS/HIGH on ANOMALOUS (R9_ML_ANOMALY_DETECTED).
 * - NEVER allows ML outage or anomaly label to override a CRITICAL/REJECTED ruling.
 * - Persists fraud_assessments, triggered_rules, and ml_attendance_features atomically.
 */
@Service
public class FraudService implements FraudEvaluationProvider {

    private static final Logger log = LoggerFactory.getLogger(FraudService.class);
    private static final ZoneId IST = ZoneId.of("Asia/Kolkata");
    private static final Set<String> VALID_LABELS = Set.of("NORMAL", "ANOMALOUS");

    private final FraudRuleEngine ruleEngine;
    private final FraudRepository repo;
    private final MlClient mlClient;
    private final TransactionTemplate txTemplate;

    public FraudService(FraudRuleEngine ruleEngine, FraudRepository repo, MlClient mlClient, TransactionTemplate txTemplate) {
        this.ruleEngine = ruleEngine;
        this.repo = repo;
        this.mlClient = mlClient;
        this.txTemplate = txTemplate;
    }

    @Override
    public FraudDecisionResult evaluate(FraudEvaluationInput input) {
        EvaluationResult base = ruleEngine.evaluate(
                input.qrStatus(),
                input.faceStatus(),
                input.deviceStatus(),
                input.locationStatus()
        );

        String finalRisk = base.riskLevel();
        String finalDecision = base.decision();
        List<TriggeredRule> finalRules = new ArrayList<>(base.triggeredRules());
        int deterministicRuleCount = finalRules.size();
        Map<String, Object> features = buildMlFeatureMap(input, base.riskLevel(), deterministicRuleCount);

        Double anomalyScore = null;
        String anomalyLabel = null;

        // Invoke optional IsolationForest prediction strictly OUTSIDE DB transactions
        if (!"PENDING".equalsIgnoreCase(finalDecision) && mlClient.isEnabled()) {
            PredictResult pred = mlClient.predictAnomaly(features);
            if (pred.available() && pred.anomalyScore() != null && Double.isFinite(pred.anomalyScore())
                    && pred.anomalyLabel() != null && VALID_LABELS.contains(pred.anomalyLabel().toUpperCase(Locale.ROOT))) {
                anomalyScore = pred.anomalyScore();
                anomalyLabel = pred.anomalyLabel().toUpperCase(Locale.ROOT);

                if ("ANOMALOUS".equals(anomalyLabel)) {
                    if ("CRITICAL".equalsIgnoreCase(finalRisk) || "REJECTED".equalsIgnoreCase(finalDecision)) {
                        // Critical deterministic rejections are never downgraded or overridden.
                    } else if ("SAFE".equalsIgnoreCase(finalDecision)) {
                        finalDecision = "SUSPICIOUS";
                        finalRisk = "HIGH";
                        finalRules.add(new TriggeredRule(
                                "R9_ML_ANOMALY_DETECTED",
                                "IsolationForest anomaly detection flagged an unusual multi-signal attendance pattern (score: " + anomalyScore + ").",
                                "WARNING"
                        ));
                    } else {
                        finalRules.add(new TriggeredRule(
                                "R9_ML_ANOMALY_DETECTED",
                                "IsolationForest anomaly detection corroborated suspicious multi-signal pattern (score: " + anomalyScore + ").",
                                "WARNING"
                        ));
                    }
                }
            } else {
                log.warn("Optional ML anomaly scoring unavailable for attemptId={}; retaining deterministic ruling ({}/{}).",
                        input.attemptId(), finalDecision, finalRisk);
            }
        }

        // Persist atomically in short DB transaction (never silently drop audit/rule rows)
        final String persistRisk = finalRisk;
        final String persistDecision = finalDecision;
        final Double persistScore = anomalyScore;
        final String persistLabel = anomalyLabel;
        final String subjectId = repo.findSubjectIdForSession(input.sessionId());
        final ContextualFeatures contextual = "PENDING".equalsIgnoreCase(persistDecision)
                ? ContextualFeatures.empty()
                : repo.collectContextualFeatures(input.attemptId(), input.sessionId(), input.studentUserId(), subjectId, TimeUtils.nowUtc());

        txTemplate.executeWithoutResult(st -> {
            String assessmentId = repo.upsertAssessment(
                    input.attemptId(), input.sessionId(), input.studentUserId(),
                    input.qrStatus(), input.faceStatus(), input.deviceStatus(), input.locationStatus(),
                    persistRisk, persistDecision, persistScore, persistLabel
            );
            repo.replaceTriggeredRules(assessmentId, finalRules);
            if (!"PENDING".equalsIgnoreCase(persistDecision)) {
                repo.upsertMlFeatures(
                        input.attemptId(), input.sessionId(), input.studentUserId(), subjectId,
                        features, contextual, deterministicRuleCount, base.riskLevel(), base.decision(),
                        persistScore, persistLabel
                );
            }
        });

        boolean retryable = "PENDING".equalsIgnoreCase(finalDecision);
        return new FraudDecisionResult(finalDecision, finalRisk, anomalyScore, anomalyLabel, true, retryable,
                "Fraud evaluation completed (" + finalDecision + ").");
    }

    /** Exact 10-feature input contract matching original FraudAssessmentService & anomaly_service.py. */
    public static Map<String, Object> buildMlFeatureMap(FraudEvaluationInput input, String deterministicRiskLevel, int ruleCount) {
        ZonedDateTime nowIst = ZonedDateTime.now(IST);
        String qr = input.qrStatus();
        String face = input.faceStatus();
        String dev = input.deviceStatus();
        String loc = input.locationStatus();

        boolean devRecognized = "DEVICE_RECOGNIZED".equalsIgnoreCase(dev) || "DEVICE_VALID".equalsIgnoreCase(dev);
        boolean devChanged = "NEW_DEVICE".equalsIgnoreCase(dev)
                || "DEVICE_MISMATCH".equalsIgnoreCase(dev)
                || "NOT_ENROLLED".equalsIgnoreCase(dev)
                || "RESET_REQUIRED".equalsIgnoreCase(dev);

        Map<String, Object> features = new LinkedHashMap<>();
        features.put("qr_valid", "QR_VALID".equalsIgnoreCase(qr) ? 1 : 0);
        features.put("face_valid", "FACE_MATCH".equalsIgnoreCase(face) ? 1 : 0);
        features.put("device_valid", devRecognized ? 1 : 0);
        features.put("location_valid", "LOCATION_VALID".equalsIgnoreCase(loc) ? 1 : 0);
        features.put("device_known", devRecognized ? 1 : 0);
        features.put("device_change_indicator", devChanged ? 1 : 0);
        features.put("attendance_hour", nowIst.getHour());
        features.put("attendance_day_of_week", nowIst.getDayOfWeek().getValue()); // ISO 1=Mon..7=Sun
        features.put("fraud_rule_count", Math.max(0, ruleCount));
        features.put("deterministic_risk_level", deterministicRiskLevel != null ? deterministicRiskLevel : "LOW");
        return features;
    }
}
