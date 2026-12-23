package com.smartattendance.device.entity;

import jakarta.persistence.*;
import java.time.LocalDateTime;

@Entity
@Table(name = "device_verification_attempts", indexes = {
        @Index(name = "idx_dev_ver_email", columnList = "student_email"),
        @Index(name = "idx_dev_ver_att", columnList = "attendance_attempt_id"),
        @Index(name = "idx_dev_ver_sess", columnList = "session_id")
})
public class DeviceVerificationAttemptEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "attempt_id", nullable = false, unique = true, length = 100)
    private String attemptId;

    @Column(name = "attendance_attempt_id", length = 100)
    private String attendanceAttemptId;

    @Column(name = "session_id", length = 100)
    private String sessionId;

    @Column(name = "student_user_id")
    private Long studentUserId;

    @Column(name = "student_email", nullable = false, length = 150)
    private String studentEmail;

    @Column(name = "submitted_fingerprint_hash", length = 255)
    private String submittedFingerprintHash;

    @Column(name = "enrolled_fingerprint_hash", length = 255)
    private String enrolledFingerprintHash;

    @Column(name = "device_label", length = 100)
    private String deviceLabel;

    @Column(name = "status", nullable = false, length = 50)
    private String status;

    @Column(name = "reason", length = 255)
    private String reason;

    @Column(name = "verified_at", nullable = false)
    private LocalDateTime verifiedAt;

    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    public DeviceVerificationAttemptEntity() {
        this.verifiedAt = LocalDateTime.now();
        this.createdAt = LocalDateTime.now();
    }

    public DeviceVerificationAttemptEntity(String attemptId, String attendanceAttemptId, String sessionId,
                                           Long studentUserId, String studentEmail,
                                           String submittedFingerprintHash, String enrolledFingerprintHash,
                                           String deviceLabel, String status, String reason) {
        this.attemptId = attemptId;
        this.attendanceAttemptId = attendanceAttemptId;
        this.sessionId = sessionId;
        this.studentUserId = studentUserId;
        this.studentEmail = studentEmail;
        this.submittedFingerprintHash = submittedFingerprintHash;
        this.enrolledFingerprintHash = enrolledFingerprintHash;
        this.deviceLabel = deviceLabel;
        this.status = status;
        this.reason = reason;
        this.verifiedAt = LocalDateTime.now();
        this.createdAt = LocalDateTime.now();
    }

    public Long getId() { return id; }
    public String getAttemptId() { return attemptId; }
    public String getAttendanceAttemptId() { return attendanceAttemptId; }
    public String getSessionId() { return sessionId; }
    public Long getStudentUserId() { return studentUserId; }
    public String getStudentEmail() { return studentEmail; }
    public String getSubmittedFingerprintHash() { return submittedFingerprintHash; }
    public String getEnrolledFingerprintHash() { return enrolledFingerprintHash; }
    public String getDeviceLabel() { return deviceLabel; }
    public String getStatus() { return status; }
    public String getReason() { return reason; }
    public LocalDateTime getVerifiedAt() { return verifiedAt; }
    public LocalDateTime getCreatedAt() { return createdAt; }
}
