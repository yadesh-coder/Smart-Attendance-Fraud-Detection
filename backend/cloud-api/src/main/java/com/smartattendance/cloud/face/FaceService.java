package com.smartattendance.cloud.face;

import com.smartattendance.cloud.exception.CloudApiException;
import com.smartattendance.cloud.face.MlClient.EmbeddingResult;
import com.smartattendance.cloud.security.CloudUserPrincipal;
import com.smartattendance.cloud.student.StudentRepository;
import com.smartattendance.cloud.student.VerificationProviders.FaceVerificationProvider;
import com.smartattendance.cloud.student.VerificationProviders.VerificationStepResult;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.multipart.MultipartFile;

import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.*;

/**
 * Real face enrollment and verification service backed by authenticated remote cloud-ml.
 * Implements FaceVerificationProvider (replaces Phase 5F fail-closed default bean).
 * - External ML inference ALWAYS runs outside DB transactions.
 * - Never logs/returns raw images or 512D biometric embeddings.
 * - No liveness / anti-spoofing model is claimed or fabricated.
 */
@Service
public class FaceService implements FaceVerificationProvider {

    private static final Logger log = LoggerFactory.getLogger(FaceService.class);
    private static final int EXPECTED_DIM = 512;
    private static final int MAX_IMAGE_BYTES = 4 * 1024 * 1024;
    private static final String MODEL_VERSION = "buffalo_sc (w600k_mbf)";
    private static final ZoneId IST = ZoneId.of("Asia/Kolkata");

    private final FaceRepository repo;
    private final StudentRepository studentRepo;
    private final MlClient mlClient;
    private final BiometricCryptoService crypto;
    private final TransactionTemplate txTemplate;

    public FaceService(FaceRepository repo, StudentRepository studentRepo, MlClient mlClient,
                       BiometricCryptoService crypto, TransactionTemplate txTemplate) {
        this.repo = repo;
        this.studentRepo = studentRepo;
        this.mlClient = mlClient;
        this.crypto = crypto;
        this.txTemplate = txTemplate;
    }

    public Map<String, Object> enrollSingle(CloudUserPrincipal actor, MultipartFile file, String frameBase64) {
        Map<String, Object> student = requireActiveStudentReady(actor);
        long studentProfileId = ((Number) student.get("id")).longValue();
        ensureNotAlreadyEnrolled(studentProfileId);

        String cleanB64 = normalizeBase64(file, frameBase64);
        if (cleanB64 == null) {
            throw new CloudApiException(HttpStatus.BAD_REQUEST, "INVALID_FACE_IMAGE",
                    "A valid image frame (<= 4 MB) is required for face enrollment.");
        }

        // External ML call strictly OUTSIDE any database transaction
        EmbeddingResult res = mlClient.extractEmbedding(cleanB64);
        if (!res.available()) {
            throw new CloudApiException(HttpStatus.SERVICE_UNAVAILABLE, "VERIFICATION_UNAVAILABLE", res.message());
        }
        if ("FACE_NOT_DETECTED".equals(res.status())) {
            throw new CloudApiException(HttpStatus.BAD_REQUEST, "FACE_NOT_DETECTED", "No face detected in submitted frame.");
        }
        if ("MULTIPLE_FACES_DETECTED".equals(res.status())) {
            throw new CloudApiException(HttpStatus.BAD_REQUEST, "MULTIPLE_FACES_DETECTED",
                    "Multiple faces detected. Please capture only a single face.");
        }
        if (!"OK".equals(res.status()) || res.embedding() == null || res.embedding().size() != EXPECTED_DIM) {
            throw new CloudApiException(HttpStatus.BAD_REQUEST, res.status(), res.message());
        }

        String serialized;
        try {
            serialized = crypto.protect(serializeEmbedding(res.embedding()), studentProfileId);
        } catch (IllegalStateException ex) {
            throw new CloudApiException(HttpStatus.SERVICE_UNAVAILABLE, "BIOMETRIC_ENCRYPTION_REQUIRED",
                    "Biometric encryption key is unavailable; enrollment refused.");
        }
        txTemplate.executeWithoutResult(st -> {
            ensureNotAlreadyEnrolled(studentProfileId);
            repo.saveCompletedEnrollment(studentProfileId, MODEL_VERSION, serialized);
            repo.updateStudentEnrollmentCompletedIfDeviceDone(studentProfileId, actor.email());
        });

        log.info("Face enrollment completed for userId={} frameId={}", actor.userId(), res.frameId());
        return Map.of(
                "status", "COMPLETED",
                "enrolled", true,
                "modelVersion", MODEL_VERSION,
                "livenessSupported", false,
                "message", "Face biometric enrollment completed successfully."
        );
    }

    public Map<String, Object> enrollMulti(CloudUserPrincipal actor, List<String> frames) {
        Map<String, Object> student = requireActiveStudentReady(actor);
        long studentProfileId = ((Number) student.get("id")).longValue();
        ensureNotAlreadyEnrolled(studentProfileId);
        if (frames == null || frames.isEmpty() || frames.size() > 5) {
            throw new CloudApiException(HttpStatus.BAD_REQUEST, "INVALID_FACE_IMAGE",
                    "Provide between 1 and 5 face frames for multi-sample enrollment.");
        }

        List<List<Double>> collected = new ArrayList<>();
        boolean mlUnavailable = false;
        for (String f : frames) {
            String clean = normalizeBase64(null, f);
            if (clean == null) continue;
            EmbeddingResult res = mlClient.extractEmbedding(clean);
            if (!res.available()) {
                mlUnavailable = true;
                break;
            }
            if ("OK".equals(res.status()) && res.embedding() != null && res.embedding().size() == EXPECTED_DIM) {
                collected.add(res.embedding());
            }
        }
        if (mlUnavailable) {
            throw new CloudApiException(HttpStatus.SERVICE_UNAVAILABLE, "VERIFICATION_UNAVAILABLE",
                    "ML face recognition service is currently unavailable.");
        }
        if (collected.isEmpty()) {
            throw new CloudApiException(HttpStatus.BAD_REQUEST, "FACE_INVALID",
                    "Failed to extract a valid 512D embedding from the submitted frames.");
        }

        List<Double> mean = computeNormalizedMean(collected);
        String serialized;
        try {
            serialized = crypto.protect(serializeEmbedding(mean), studentProfileId);
        } catch (IllegalStateException ex) {
            throw new CloudApiException(HttpStatus.SERVICE_UNAVAILABLE, "BIOMETRIC_ENCRYPTION_REQUIRED",
                    "Biometric encryption key is unavailable; enrollment refused.");
        }
        txTemplate.executeWithoutResult(st -> {
            ensureNotAlreadyEnrolled(studentProfileId);
            repo.saveCompletedEnrollment(studentProfileId, MODEL_VERSION, serialized);
            repo.updateStudentEnrollmentCompletedIfDeviceDone(studentProfileId, actor.email());
        });

        log.info("Multi-sample face enrollment completed for userId={} samples={}", actor.userId(), collected.size());
        return Map.of(
                "status", "COMPLETED",
                "enrolled", true,
                "samplesProcessed", collected.size(),
                "modelVersion", MODEL_VERSION,
                "livenessSupported", false,
                "message", "Face biometric multi-sample enrollment completed successfully."
        );
    }

    public Map<String, Object> verifyFaceEndpoint(
            CloudUserPrincipal actor, MultipartFile file, String frameBase64, String sessionId, String attemptId
    ) {
        Map<String, Object> student = requireActiveStudentReady(actor);
        long studentProfileId = ((Number) student.get("id")).longValue();
        String sid = blankToNull(sessionId);
        String aid = blankToNull(attemptId);

        // Validate session + attempt ownership when supplied
        if (sid != null) {
            Map<String, Object> sess = studentRepo.findSessionSafeByIdentifier(sid)
                    .orElseThrow(() -> new CloudApiException(HttpStatus.NOT_FOUND, "SESSION_NOT_FOUND", "Attendance session not found."));
            String st = FaceRepository.str(sess.get("status"), "").toUpperCase(Locale.ROOT);
            if (!"LIVE".equals(st) && !"ACTIVE".equals(st) || isSessionExpired(sess)) {
                throw new CloudApiException(HttpStatus.CONFLICT, "SESSION_EXPIRED", "Attendance session is closed, cancelled, or expired.");
            }
            sid = FaceRepository.str(sess.get("session_id"), sid);
            if (aid != null) {
                String canonicalSid = sid;
                studentRepo.findAttemptByAttemptId(aid, actor.userId())
                        .filter(a -> canonicalSid.equalsIgnoreCase(FaceRepository.str(a.get("session_id"), "")))
                        .orElseThrow(() -> new CloudApiException(HttpStatus.NOT_FOUND, "ATTEMPT_NOT_FOUND",
                                "Verification attempt not found for this student and session."));
            }
        }

        // Load stored template (decrypt if encrypted; fail closed on key/tag failure; never log or return)
        Optional<Map<String, Object>> enrollOpt = repo.findLatestEnrollmentInternal(studentProfileId);
        List<Double> storedEmb = null;
        boolean hasCompletedEnrollment = false;
        if (enrollOpt.isPresent()) {
            String st = FaceRepository.str(enrollOpt.get().get("status"), "").toUpperCase(Locale.ROOT);
            if ("COMPLETED".equals(st) || "REGISTERED".equals(st)) {
                String rawStored = FaceRepository.str(enrollOpt.get().get("template_reference"), null);
                if (rawStored != null && !rawStored.isBlank()) {
                    hasCompletedEnrollment = true;
                    try {
                        String plain = crypto.unprotect(rawStored, studentProfileId);
                        storedEmb = deserializeEmbedding(plain);
                    } catch (IllegalStateException ex) {
                        log.error("Biometric template decryption failed for userId={}", actor.userId());
                        syncFaceStatus(aid, actor.userId(), sid, "SERVICE_UNAVAILABLE");
                        throw new CloudApiException(HttpStatus.SERVICE_UNAVAILABLE, "BIOMETRIC_TEMPLATE_ERROR",
                                "Stored biometric template could not be verified securely.");
                    }
                }
            }
        }
        if (storedEmb == null || storedEmb.size() != EXPECTED_DIM) {
            if (hasCompletedEnrollment) {
                log.error("Stored biometric template failed format validation for userId={}", actor.userId());
                syncFaceStatus(aid, actor.userId(), sid, "SERVICE_UNAVAILABLE");
                throw new CloudApiException(HttpStatus.SERVICE_UNAVAILABLE, "BIOMETRIC_TEMPLATE_ERROR",
                        "Stored biometric template is corrupted or incompatible and could not be verified.");
            }
            syncFaceStatus(aid, actor.userId(), sid, "NOT_ENROLLED");
            return Map.of(
                    "status", "FACE_ENROLLMENT_REQUIRED",
                    "verified", false,
                    "isMatch", false,
                    "similarity", 0.0,
                    "message", "Complete face biometric enrollment before verification."
            );
        }

        String cleanB64 = normalizeBase64(file, frameBase64);
        if (cleanB64 == null) {
            syncFaceStatus(aid, actor.userId(), sid, "FACE_INVALID");
            return Map.of(
                    "status", "FACE_INVALID",
                    "verified", false,
                    "isMatch", false,
                    "similarity", 0.0,
                    "message", "Valid image frame is required for face verification."
            );
        }

        // External ML call strictly OUTSIDE any database transaction
        EmbeddingResult liveRes = mlClient.extractEmbedding(cleanB64);
        if (!liveRes.available()) {
            syncFaceStatus(aid, actor.userId(), sid, "SERVICE_UNAVAILABLE");
            throw new CloudApiException(HttpStatus.SERVICE_UNAVAILABLE, "VERIFICATION_UNAVAILABLE", liveRes.message());
        }
        if (!"OK".equals(liveRes.status()) || liveRes.embedding() == null || liveRes.embedding().size() != EXPECTED_DIM) {
            syncFaceStatus(aid, actor.userId(), sid, liveRes.status());
            return Map.of(
                    "status", liveRes.status(),
                    "verified", false,
                    "isMatch", false,
                    "similarity", 0.0,
                    "message", liveRes.message()
            );
        }

        double threshold = repo.findFaceRecognitionThreshold();
        double similarity = computeCosineSimilarity(storedEmb, liveRes.embedding());
        double rounded = Math.round(similarity * 10000.0) / 10000.0;
        boolean isMatch = similarity >= threshold;
        String finalStatus = isMatch ? "FACE_MATCH" : "FACE_MISMATCH";

        syncFaceStatus(aid, actor.userId(), sid, finalStatus);
        log.info("Face verification: userId={} frameId={} similarity={} threshold={} result={}",
                actor.userId(), liveRes.frameId(), rounded, threshold, finalStatus);

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("status", finalStatus);
        out.put("verified", isMatch);
        out.put("isMatch", isMatch);
        out.put("similarity", rounded);
        out.put("threshold", threshold);
        out.put("model", "ArcFace");
        out.put("embeddingDimension", EXPECTED_DIM);
        out.put("livenessSupported", false);
        out.put("message", isMatch
                ? "Face biometric verified successfully against stored enrollment."
                : "Face biometric mismatch. Submitted face does not match stored enrollment.");
        return out;
    }

    /** Concrete FaceVerificationProvider reading persisted attempt-bound server face_status. */
    @Override
    public VerificationStepResult verifyFace(long studentUserId, String sessionId, String attemptId) {
        if (!mlClient.isEnabled()) {
            return VerificationStepResult.unavailable("Face");
        }
        Optional<String> statusOpt = repo.findAttemptFaceStatus(studentUserId, sessionId, attemptId);
        if (statusOpt.isEmpty() || statusOpt.get() == null || statusOpt.get().isBlank()
                || "NOT_AVAILABLE".equalsIgnoreCase(statusOpt.get())
                || "SERVICE_UNAVAILABLE".equalsIgnoreCase(statusOpt.get())) {
            return VerificationStepResult.unavailable("Face");
        }
        String st = statusOpt.get().trim().toUpperCase(Locale.ROOT);
        if ("FACE_MATCH".equals(st)) {
            return new VerificationStepResult("FACE_MATCH", true, true, false, "Face matched stored enrollment.");
        }
        boolean retryable = Set.of("FACE_NOT_DETECTED", "MULTIPLE_FACES_DETECTED", "FACE_POOR_QUALITY", "FACE_INVALID").contains(st);
        return new VerificationStepResult(st, false, true, retryable, "Face verification did not match (" + st + ").");
    }

    // ================= HELPERS =================

    private void ensureNotAlreadyEnrolled(long studentProfileId) {
        repo.findLatestEnrollmentInternal(studentProfileId).ifPresent(e -> {
            String st = FaceRepository.str(e.get("status"), "").toUpperCase(Locale.ROOT);
            String tpl = FaceRepository.str(e.get("template_reference"), "");
            if (("COMPLETED".equals(st) || "REGISTERED".equals(st)) && !tpl.isBlank()) {
                throw new CloudApiException(HttpStatus.CONFLICT, "FACE_ALREADY_ENROLLED",
                        "A completed face enrollment already exists for this account. Contact an administrator for reset.");
            }
        });
    }

    private void syncFaceStatus(String attemptId, long studentUserId, String sessionId, String status) {
        if (attemptId != null && sessionId != null) {
            txTemplate.executeWithoutResult(tx -> repo.updateAttemptFaceStatus(attemptId, studentUserId, sessionId, status));
        }
    }

    private Map<String, Object> requireActiveStudentReady(CloudUserPrincipal actor) {
        Map<String, Object> stu = studentRepo.findStudentByUserId(actor.userId())
                .orElseThrow(() -> new CloudApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "Student profile not found."));
        if (!"ACTIVE".equalsIgnoreCase(FaceRepository.str(stu.get("status"), ""))) {
            throw new CloudApiException(HttpStatus.FORBIDDEN, "ACCOUNT_DISABLED", "Student account is inactive.");
        }
        if (studentRepo.isMustChangePassword(actor.userId())) {
            throw new CloudApiException(HttpStatus.FORBIDDEN, "PASSWORD_CHANGE_REQUIRED",
                    "Complete mandatory password change first.");
        }
        return stu;
    }

    private static String normalizeBase64(MultipartFile file, String rawB64) {
        try {
            if (file != null && !file.isEmpty()) {
                if (file.getSize() > MAX_IMAGE_BYTES) return null;
                return Base64.getEncoder().encodeToString(file.getBytes());
            }
            if (rawB64 != null && !rawB64.isBlank()) {
                String clean = rawB64.contains(",") ? rawB64.substring(rawB64.indexOf(',') + 1) : rawB64;
                clean = clean.replaceAll("\\s+", "");
                if (clean.length() < 64 || clean.length() > (MAX_IMAGE_BYTES * 4 / 3 + 128)) return null;
                Base64.getDecoder().decode(clean);
                return clean;
            }
        } catch (Exception ex) {
            return null;
        }
        return null;
    }

    public static double computeCosineSimilarity(List<Double> v1, List<Double> v2) {
        if (v1 == null || v2 == null || v1.size() != EXPECTED_DIM || v2.size() != EXPECTED_DIM) return 0.0;
        double dot = 0.0, n1 = 0.0, n2 = 0.0;
        for (int i = 0; i < EXPECTED_DIM; i++) {
            double a = v1.get(i), b = v2.get(i);
            if (!Double.isFinite(a) || !Double.isFinite(b)) return 0.0;
            dot += a * b;
            n1 += a * a;
            n2 += b * b;
        }
        double denom = Math.sqrt(n1) * Math.sqrt(n2);
        return (denom > 1e-6 && Double.isFinite(denom)) ? (dot / denom) : 0.0;
    }

    private static List<Double> computeNormalizedMean(List<List<Double>> list) {
        double[] sum = new double[EXPECTED_DIM];
        for (List<Double> emb : list) {
            for (int i = 0; i < EXPECTED_DIM; i++) sum[i] += emb.get(i);
        }
        double sq = 0.0;
        for (int i = 0; i < EXPECTED_DIM; i++) {
            sum[i] /= list.size();
            sq += sum[i] * sum[i];
        }
        double norm = Math.sqrt(sq);
        List<Double> out = new ArrayList<>(EXPECTED_DIM);
        for (int i = 0; i < EXPECTED_DIM; i++) out.add(norm > 1e-6 ? sum[i] / norm : 0.0);
        return out;
    }

    private static String serializeEmbedding(List<Double> emb) {
        StringBuilder sb = new StringBuilder(EXPECTED_DIM * 10);
        sb.append('[');
        for (int i = 0; i < emb.size(); i++) {
            if (i > 0) sb.append(',');
            sb.append(emb.get(i));
        }
        sb.append(']');
        return sb.toString();
    }

    private static List<Double> deserializeEmbedding(String raw) {
        if (raw == null || !raw.startsWith("[") || !raw.endsWith("]")) return null;
        try {
            String inner = raw.substring(1, raw.length() - 1).trim();
            if (inner.isEmpty()) return null;
            String[] parts = inner.split(",");
            if (parts.length != EXPECTED_DIM) return null;
            List<Double> out = new ArrayList<>(EXPECTED_DIM);
            for (String p : parts) {
                double d = Double.parseDouble(p.trim());
                if (!Double.isFinite(d)) return null;
                out.add(d);
            }
            return out;
        } catch (Exception ex) {
            return null;
        }
    }

    private boolean isSessionExpired(Map<String, Object> s) {
        try {
            LocalDate d = LocalDate.parse(FaceRepository.str(s.get("session_date"), ""));
            String endRaw = FaceRepository.str(s.get("end_time"), "");
            LocalTime t = LocalTime.parse(endRaw.length() >= 5 ? endRaw.substring(0, 5) : endRaw);
            return ZonedDateTime.now(IST).isAfter(ZonedDateTime.of(d, t, IST));
        } catch (Exception ex) { return false; }
    }

    private static String blankToNull(String v) { return (v == null || v.isBlank()) ? null : v.trim(); }
}
