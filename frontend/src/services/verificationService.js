import { apiClient } from './apiClient';

export const verificationService = {
  async verifyQR(sessionId, qrData) {
    try {
      const res = await apiClient.post('/api/student/attendance/verify-qr', { qrToken: qrData, sessionId });
      return {
        isValid: res.qrStatus === 'QR_VALID',
        sessionId: res.sessionId || sessionId,
        statusMessage: 'QR Code Validated Successfully',
        status: 'VERIFIED',
        verificationAttemptId: res.verificationAttemptId || res.attemptId,
        faceStatus: res.faceStatus || 'NOT_AVAILABLE',
        locationStatus: res.locationStatus || 'NOT_AVAILABLE',
        deviceStatus: res.deviceStatus || 'NOT_AVAILABLE',
        overallStatus: res.overallStatus || 'PENDING',
      };
    } catch (err) {
      const msg = err?.response?.data?.message || err?.message || 'QR Verification failed.';
      return {
        isValid: false,
        sessionId: sessionId || '',
        statusMessage: msg,
        status: 'FAILED',
      };
    }
  },

  async verifyCode(attendanceCode) {
    try {
      const res = await apiClient.post('/api/student/attendance/verify-code', { attendanceCode });
      return {
        isValid: res.qrStatus === 'QR_VALID',
        sessionId: res.sessionId,
        statusMessage: 'Attendance Code Verified Successfully',
        status: 'VERIFIED',
        verificationAttemptId: res.verificationAttemptId || res.attemptId,
        faceStatus: res.faceStatus || 'NOT_AVAILABLE',
        locationStatus: res.locationStatus || 'NOT_AVAILABLE',
        deviceStatus: res.deviceStatus || 'NOT_AVAILABLE',
        overallStatus: res.overallStatus || 'PENDING',
      };
    } catch (err) {
      const msg = err?.response?.data?.message || err?.message || 'Invalid or expired attendance code.';
      return {
        isValid: false,
        sessionId: '',
        statusMessage: msg,
        status: 'FAILED',
      };
    }
  },

  async verifyFace(frameBase64, sessionId) {
    try {
      const payload = {};
      if (frameBase64) payload.frame = frameBase64;
      if (sessionId) payload.sessionId = sessionId;

      const res = await apiClient.post('/api/student/face/verify', payload);

      const statusStr = res.status || (res.verified ? 'FACE_MATCH' : 'FACE_MISMATCH');
      const isMatch = res.verified === true || statusStr === 'FACE_MATCH';

      return {
        isMatch: isMatch,
        status: isMatch ? 'VERIFIED' : (statusStr === 'FACE_ENROLLMENT_REQUIRED' ? 'NOT_AVAILABLE' : 'FAILED'),
        rawStatus: statusStr,
        confidenceScore: isMatch ? 0.96 : 0.0,
        statusMessage: res.message || (isMatch ? 'Face biometric frame verified successfully.' : 'Face verification failed.'),
      };
    } catch (err) {
      const msg = err?.response?.data?.message || err?.message || 'Face verification service error.';
      const statusStr = err?.response?.data?.status || (msg.toLowerCase().includes('unavailable') ? 'SERVICE_UNAVAILABLE' : 'FAILED');
      return {
        isMatch: false,
        status: statusStr === 'SERVICE_UNAVAILABLE' ? 'NOT_AVAILABLE' : 'FAILED',
        rawStatus: statusStr === 'SERVICE_UNAVAILABLE' ? 'SERVICE_UNAVAILABLE' : 'FACE_MISMATCH',
        statusMessage: msg,
      };
    }
  },

  async verifyGeolocation(
    lat,
    lng,
    sessionId,
    accuracyMeters
  ) {
    try {
      const res = await apiClient.post('/api/student/location/verify', {
        sessionId,
        latitude: lat,
        longitude: lng,
        accuracyMeters: accuracyMeters || 10.0,
        accuracy: accuracyMeters || 10.0,
      });

      const isVerified = res.verified === true || res.status === 'LOCATION_VALID';
      return {
        isWithinRange: isVerified,
        status: isVerified ? 'VERIFIED' : 'FAILED',
        rawStatus: isVerified ? 'LOCATION_VALID' : 'OUT_OF_BOUNDS',
        distanceMeters: res.distanceMeters,
        statusMessage: res.message || (isVerified ? 'Location verified within session attendance area.' : 'Location verification failed.'),
      };
    } catch (err) {
      const msg = err?.response?.data?.message || err?.message || 'Location verification service error.';
      return {
        isWithinRange: false,
        status: 'FAILED',
        rawStatus: 'OUT_OF_BOUNDS',
        statusMessage: msg,
      };
    }
  },

  async verifyDevice(deviceSignals) {
    try {
      const signals = deviceSignals || {
        userAgent: typeof navigator !== 'undefined' ? navigator.userAgent : 'Browser',
        platform: typeof navigator !== 'undefined' ? navigator.platform : 'Desktop',
        language: typeof navigator !== 'undefined' ? navigator.language : 'en-US',
        screenDimensions: typeof window !== 'undefined' ? `${window.screen.width}x${window.screen.height}x${window.screen.colorDepth || 24}` : '1920x1080x24',
        timezone: typeof Intl !== 'undefined' ? Intl.DateTimeFormat().resolvedOptions().timeZone : 'UTC',
        hardwareConcurrency: typeof navigator !== 'undefined' ? String(navigator.hardwareConcurrency || 4) : '4',
        deviceMemory: typeof navigator !== 'undefined' && (navigator).deviceMemory ? String((navigator).deviceMemory) : '8',
        touchSupport: typeof navigator !== 'undefined' ? String(navigator.maxTouchPoints || 0) : '0',
        deviceLabel: typeof navigator !== 'undefined' ? `${navigator.platform || 'Desktop'} Web Browser` : 'Primary Device',
      };

      const res = await apiClient.post('/api/student/device/enroll', signals);
      const isOk = res.status === 'COMPLETED' || res.enrolled === true;
      return {
        isRecognized: isOk,
        status: isOk ? 'VERIFIED' : 'SUSPICIOUS',
        rawStatus: isOk ? 'DEVICE_RECOGNIZED' : 'NEW_DEVICE',
        statusMessage: res.message || 'Device signals verified successfully.',
      };
    } catch (err) {
      const msg = err?.response?.data?.message || err?.message || 'Device verification failed.';
      return {
        isRecognized: false,
        status: 'FAILED',
        rawStatus: 'DEVICE_MISMATCH',
        statusMessage: msg,
      };
    }
  },

  async getFraudAssessmentByAttempt(attemptId) {
    try {
      return await apiClient.get(`/api/fraud/assessments/attempt/${attemptId}`);
    } catch {
      return null;
    }
  },

  async getFraudAssessmentBySession(sessionId) {
    try {
      return await apiClient.get(`/api/fraud/assessments/session/${sessionId}`);
    } catch {
      return [];
    }
  },

  async evaluateFinalDecision(sessionId, stepData) {
    try {
      // 1. Fetch current student profile to get studentUserId
      const profile = await apiClient.get('/api/student/profile');
      const studentUserId = profile.userId || profile.id;

      const rawFace = stepData.rawFaceStatus && stepData.rawFaceStatus !== 'NOT_AVAILABLE'
        ? stepData.rawFaceStatus
        : (stepData.faceVerified ? 'FACE_MATCH' : 'FACE_MISMATCH');
      const rawDevice = stepData.rawDeviceStatus && stepData.rawDeviceStatus !== 'NOT_AVAILABLE'
        ? stepData.rawDeviceStatus
        : (stepData.deviceVerified ? 'DEVICE_RECOGNIZED' : 'NEW_DEVICE');
      const rawLocation = stepData.rawLocationStatus && stepData.rawLocationStatus !== 'NOT_AVAILABLE'
        ? stepData.rawLocationStatus
        : (stepData.locationVerified ? 'LOCATION_VALID' : 'OUT_OF_BOUNDS');

      // 2. Submit multi-signal update to ATTENDANCE-SERVICE
      const updateRes = await apiClient.put('/api/student/attendance/location-status', {
        sessionId: sessionId,
        studentUserId: studentUserId,
        faceStatus: rawFace,
        deviceStatus: rawDevice,
        locationStatus: rawLocation,
      });

      const attemptId = updateRes.verificationAttemptId || updateRes.attemptId || stepData.attemptId;

      // 3. Evaluate Fraud Service Assessment
      let fraudAssessment = null;
      if (attemptId) {
        fraudAssessment = await this.getFraudAssessmentByAttempt(attemptId);
      }

      // 4. Invoke ML Service Feature Generation & IsolationForest Inference
      let mlData = null;
      if (attemptId) {
        try {
          mlData = await apiClient.post('/api/ml/features/generate', { attemptId });
        } catch (e) {
          console.warn('ML Service feature generation skipped or pending:', e);
        }
      }

      const decision = fraudAssessment?.decision || updateRes.overallStatus || 'PENDING';
      const riskLevel = fraudAssessment?.riskLevel || (decision === 'SAFE' ? 'LOW' : decision === 'SUSPICIOUS' ? 'MEDIUM' : 'HIGH');
      const attendanceStatus = decision === 'SAFE' ? 'PRESENT' : decision === 'SUSPICIOUS' ? 'PENDING_REVIEW' : decision === 'REJECTED' ? 'REJECTED' : 'PENDING';

      return {
        attemptId: attemptId,
        status: decision,
        overallStatus: decision,
        finalAttendanceStatus: attendanceStatus,
        attendanceStatus: attendanceStatus,
        fraudStatus: decision,
        riskLevel: riskLevel,
        riskScore: riskLevel === 'LOW' ? 5 : riskLevel === 'HIGH' ? 65 : riskLevel === 'CRITICAL' ? 95 : 25,
        rawQrStatus: 'QR_VALID',
        rawFaceStatus: rawFace,
        rawDeviceStatus: rawDevice,
        rawLocationStatus: rawLocation,
        mlAnomalyScore: mlData?.anomaly_score ?? null,
        mlAnomalyLabel: mlData?.anomaly_label ?? null,
        failedStep: decision === 'REJECTED' ? (rawFace === 'FACE_MISMATCH' ? 'FACE' : rawLocation === 'OUT_OF_BOUNDS' ? 'LOCATION' : 'DEVICE') : null,
        verificationSummary: {
          qrStatus: 'VERIFIED',
          faceStatus: rawFace === 'FACE_MATCH' ? 'VERIFIED' : 'FAILED',
          locationStatus: rawLocation === 'LOCATION_VALID' ? 'VERIFIED' : 'FAILED',
          deviceStatus: rawDevice === 'DEVICE_RECOGNIZED' ? 'VERIFIED' : rawDevice === 'NEW_DEVICE' ? 'SUSPICIOUS' : 'FAILED',
        },
        message: decision === 'SAFE'
          ? 'Multi-factor verification complete. Attendance recorded as PRESENT.'
          : decision === 'SUSPICIOUS'
          ? 'Attendance flagged for review due to new device or signal warning.'
          : 'Attendance verification REJECTED by fraud security engine.',
      };
    } catch (err) {
      console.error('Final decision evaluation error:', err);
      return {
        status: 'REJECTED',
        overallStatus: 'REJECTED',
        finalAttendanceStatus: 'REJECTED',
        attendanceStatus: 'REJECTED',
        fraudStatus: 'REJECTED',
        riskLevel: 'CRITICAL',
        riskScore: 99,
        failedStep: 'LOCATION',
        verificationSummary: {
          qrStatus: 'VERIFIED',
          faceStatus: 'FAILED',
          locationStatus: 'FAILED',
          deviceStatus: 'FAILED',
        },
        message: err?.response?.data?.message || err?.message || 'Attendance analysis failed on backend.',
      };
    }
  },
};
