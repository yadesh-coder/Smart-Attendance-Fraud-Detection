import { apiClient } from './apiClient';
import { isProductionMode } from '../utils/backendMode';

const NON_RETRY_FACE_STATUSES = new Set([
  'FACE_ENROLLMENT_REQUIRED',
  'BIOMETRIC_TEMPLATE_ERROR',
  'SERVICE_UNAVAILABLE',
  'NETWORK_ERROR',
  'AUTHENTICATION_ERROR',
]);

const KNOWN_FACE_FAILURE_STATUSES = new Set([
  'FACE_MISMATCH',
  'FACE_NOT_DETECTED',
  'MULTIPLE_FACES_DETECTED',
  'FACE_POOR_QUALITY',
  'FACE_INVALID',
  'FACE_ENROLLMENT_REQUIRED',
  'BIOMETRIC_TEMPLATE_ERROR',
  'SERVICE_UNAVAILABLE',
  'NETWORK_ERROR',
  'AUTHENTICATION_ERROR',
]);

export function classifyFaceVerificationError(err) {
  const data = err?.data || err?.response?.data || null;
  const httpStatus = err?.status ?? err?.response?.status ?? null;
  const rawCode = String(data?.code || (typeof data?.status === 'string' ? data.status : '') || '').trim().toUpperCase();
  const msg = data?.message || err?.message || 'Face verification service is temporarily unavailable.';

  if (httpStatus === 401 || rawCode === 'UNAUTHORIZED' || rawCode === 'TOKEN_EXPIRED' || rawCode === 'TOKEN_REVOKED') {
    return {
      isMatch: false,
      status: 'NOT_AVAILABLE',
      rawStatus: 'AUTHENTICATION_ERROR',
      httpStatus,
      confidenceScore: null,
      statusMessage: msg || 'Your session has expired. Please sign in again.',
    };
  }
  if (rawCode === 'BIOMETRIC_TEMPLATE_ERROR' || rawCode === 'BIOMETRIC_ENCRYPTION_REQUIRED') {
    return {
      isMatch: false,
      status: 'NOT_AVAILABLE',
      rawStatus: 'BIOMETRIC_TEMPLATE_ERROR',
      httpStatus,
      confidenceScore: null,
      statusMessage: msg || 'Stored biometric template could not be verified securely.',
    };
  }
  if (rawCode === 'FACE_ENROLLMENT_REQUIRED') {
    return {
      isMatch: false,
      status: 'NOT_AVAILABLE',
      rawStatus: 'FACE_ENROLLMENT_REQUIRED',
      httpStatus,
      confidenceScore: null,
      statusMessage: msg || 'Complete face biometric enrollment before verification.',
    };
  }
  if (['FACE_NOT_DETECTED', 'MULTIPLE_FACES_DETECTED', 'FACE_POOR_QUALITY', 'FACE_INVALID'].includes(rawCode)) {
    return {
      isMatch: false,
      status: 'FAILED',
      rawStatus: rawCode,
      httpStatus,
      confidenceScore: null,
      statusMessage: msg,
    };
  }
  if (data?.backendUnavailable === true || httpStatus === 0 || err?.name === 'TypeError') {
    return {
      isMatch: false,
      status: 'NOT_AVAILABLE',
      rawStatus: 'NETWORK_ERROR',
      httpStatus,
      confidenceScore: null,
      statusMessage: msg || 'Network error while reaching the verification server. Please check your connection and retry.',
    };
  }
  // Timeouts, 5xx, ML/DB unavailability, or any unexpected error MUST NOT be mislabelled as FACE_MISMATCH.
  return {
    isMatch: false,
    status: 'NOT_AVAILABLE',
    rawStatus: 'SERVICE_UNAVAILABLE',
    httpStatus,
    confidenceScore: null,
    statusMessage: msg || 'Face verification service is temporarily unavailable. Please retry.',
  };
}

export const verificationService = {
  async verifyQR(sessionId, qrData) {
    try {
      const payload = { qrToken: qrData };
      if (sessionId && sessionId !== 'live-session-id') {
        payload.sessionId = sessionId;
      }
      const res = await apiClient.post('/api/student/attendance/verify-qr', payload);
      const isValid = res.qrStatus === 'QR_VALID';
      if (isValid) {
        apiClient.invalidateCache(['/api/student/attendance/history']);
      }
      return {
        isValid,
        sessionId: res.sessionId || sessionId,
        statusMessage: isValid ? 'QR Code Validated Successfully' : (res.message || 'Invalid attendance QR.'),
        status: isValid ? 'VERIFIED' : 'FAILED',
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

  async verifyCode(attendanceCode, sessionId) {
    try {
      const payload = { attendanceCode };
      if (sessionId && sessionId !== 'live-session-id') {
        payload.sessionId = sessionId;
      }
      const res = await apiClient.post('/api/student/attendance/verify-code', payload);
      const isValid = res.qrStatus === 'QR_VALID';
      return {
        isValid,
        sessionId: res.sessionId,
        statusMessage: isValid ? 'Attendance Code Verified Successfully' : (res.message || 'Invalid or expired attendance code.'),
        status: isValid ? 'VERIFIED' : 'FAILED',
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

  async verifyFace(frameBase64, sessionId, attemptId) {
    try {
      const payload = {};
      if (frameBase64) payload.frame = frameBase64;
      if (sessionId) payload.sessionId = sessionId;
      if (attemptId) payload.attemptId = attemptId;

      const res = await apiClient.post('/api/student/face/verify', payload);

      const backendStatus = typeof res?.status === 'string' && res.status.trim()
        ? res.status.trim().toUpperCase()
        : '';
      const isMatch = backendStatus === 'FACE_MATCH'
        ? res?.verified !== false
        : (res?.verified === true && backendStatus === '');

      if (isMatch) {
        return {
          isMatch: true,
          status: 'VERIFIED',
          rawStatus: 'FACE_MATCH',
          confidenceScore: typeof res?.similarity === 'number' ? res.similarity : null,
          statusMessage: res?.message || 'Face biometric frame verified successfully.',
        };
      }

      // Only report FACE_MISMATCH when the backend explicitly performed comparison and returned FACE_MISMATCH.
      const resolvedRaw = KNOWN_FACE_FAILURE_STATUSES.has(backendStatus)
        ? backendStatus
        : 'SERVICE_UNAVAILABLE';
      return {
        isMatch: false,
        status: NON_RETRY_FACE_STATUSES.has(resolvedRaw) ? 'NOT_AVAILABLE' : 'FAILED',
        rawStatus: resolvedRaw,
        confidenceScore: typeof res?.similarity === 'number' ? res.similarity : null,
        statusMessage: res?.message || (
          resolvedRaw === 'FACE_MISMATCH'
            ? 'Submitted face does not match stored student enrollment.'
            : 'Face verification could not be completed. Please try again.'
        ),
      };
    } catch (err) {
      return classifyFaceVerificationError(err);
    }
  },

  async verifyGeolocation(
    lat,
    lng,
    sessionId,
    accuracyMeters,
    timestamp,
    attemptId
  ) {
    try {
      const res = await apiClient.post('/api/student/location/verify', {
        sessionId,
        attemptId: attemptId || undefined,
        latitude: lat,
        longitude: lng,
        accuracy: accuracyMeters ?? null,
        timestamp: timestamp ?? null,
      });

      const isVerified = res.verified === true || res.status === 'LOCATION_VALID';
      return {
        isWithinRange: isVerified,
        status: isVerified ? 'VERIFIED' : (res.retryable ? 'UNCERTAIN' : 'FAILED'),
        rawStatus: res.status || (isVerified ? 'LOCATION_VALID' : 'LOCATION_OUTSIDE_RADIUS'),
        distanceMeters: res.distanceMeters ?? null,
        allowedRadiusMeters: res.allowedRadiusMeters ?? null,
        accuracyMeters: res.accuracyMeters ?? accuracyMeters ?? null,
        referenceAccuracyMeters: res.referenceAccuracyMeters ?? null,
        locationQuality: res.locationQuality || null,
        retryable: Boolean(res.retryable),
        errorCode: res.errorCode || null,
        statusMessage: res.message || (isVerified ? 'Location verified within session attendance area.' : 'Location verification failed.'),
      };
    } catch (err) {
      const msg = err?.response?.data?.message || err?.message || 'Location verification service error.';
      const status = err?.status || err?.response?.status || null;
      const isUnavailable = status === 0 || status >= 500 || msg.toLowerCase().includes('unavailable') || msg.toLowerCase().includes('timed out');
      return {
        isWithinRange: false,
        status: isUnavailable ? 'SERVICE_UNAVAILABLE' : 'FAILED',
        rawStatus: err?.response?.data?.status || (isUnavailable ? 'SERVICE_UNAVAILABLE' : 'LOCATION_INVALID'),
        retryable: isUnavailable,
        errorCode: isUnavailable ? 'SERVICE_UNAVAILABLE' : 'SERVICE_ERROR',
        statusMessage: isUnavailable ? 'Location verification service is temporarily unavailable. Please try again.' : msg,
      };
    }
  },

  async verifyDevice(deviceSignals, sessionId, attemptId) {
    try {
      const signals = {
        ...(deviceSignals || {
          userAgent: typeof navigator !== 'undefined' ? navigator.userAgent : 'Browser',
          platform: typeof navigator !== 'undefined' ? navigator.platform : 'Desktop',
          language: typeof navigator !== 'undefined' ? navigator.language : 'en-US',
          screenDimensions: typeof window !== 'undefined' ? `${window.screen.width}x${window.screen.height}x${window.screen.colorDepth || 24}` : '1920x1080x24',
          timezone: typeof Intl !== 'undefined' ? Intl.DateTimeFormat().resolvedOptions().timeZone : 'UTC',
          hardwareConcurrency: typeof navigator !== 'undefined' ? String(navigator.hardwareConcurrency || 4) : '4',
          deviceMemory: typeof navigator !== 'undefined' && (navigator).deviceMemory ? String((navigator).deviceMemory) : '8',
          touchSupport: typeof navigator !== 'undefined' ? String(navigator.maxTouchPoints || 0) : '0',
          deviceLabel: typeof navigator !== 'undefined' ? `${navigator.platform || 'Desktop'} Web Browser` : 'Primary Device',
        }),
        ...(sessionId ? { sessionId } : {}),
        ...(attemptId ? { attemptId } : {}),
      };

      const res = await apiClient.post('/api/student/device/verify', signals);
      const rawStatus = res.rawStatus || res.status || 'DEVICE_MISMATCH';
      const isOk = res.verified === true || res.status === 'DEVICE_VALID' || res.status === 'DEVICE_RECOGNIZED';
      const isSuspicious = rawStatus === 'NEW_DEVICE';
      return {
        isRecognized: isOk,
        status: isOk ? 'VERIFIED' : (isSuspicious ? 'SUSPICIOUS' : 'FAILED'),
        rawStatus: isOk ? 'DEVICE_RECOGNIZED' : rawStatus,
        statusMessage: res.message || (isOk ? 'Device fingerprint verified successfully.' : 'Device verification failed.'),
      };
    } catch (err) {
      const msg = err?.response?.data?.message || err?.message || 'Device verification failed.';
      return {
        isRecognized: false,
        status: 'FAILED',
        rawStatus: err?.response?.data?.status || 'DEVICE_MISMATCH',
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

      // 2. Request server-authoritative evaluation (never send client-side face/device/location statuses)
      const updateRes = await apiClient.post('/api/student/attendance/evaluate', {
        sessionId: sessionId,
        attemptId: stepData.attemptId || undefined,
        studentUserId: studentUserId,
      });

      const attemptId = updateRes.verificationAttemptId || updateRes.attemptId || stepData.attemptId;
      const rawQr = updateRes.qrStatus || 'NOT_AVAILABLE';
      const rawFace = updateRes.faceStatus || 'NOT_AVAILABLE';
      const rawDevice = updateRes.deviceStatus || 'NOT_AVAILABLE';
      const rawLocation = updateRes.locationStatus || 'NOT_AVAILABLE';

      // 3. In production cloud-api, evaluate response is authoritative (students cannot read confidential /api/fraud/assessments/*)
      let fraudAssessment = null;
      if (attemptId && !isProductionMode()) {
        fraudAssessment = await this.getFraudAssessmentByAttempt(attemptId);
      }

      const decision = fraudAssessment?.decision || updateRes.decision || updateRes.overallStatus || 'PENDING';
      const riskLevel = fraudAssessment?.riskLevel || updateRes.riskLevel || null;
      const explicitAttendanceStatus = updateRes.attendanceStatus || updateRes.finalAttendanceStatus || null;
      const attendanceStatus = explicitAttendanceStatus || (decision === 'SAFE' ? 'PRESENT' : decision === 'SUSPICIOUS' ? 'SUSPICIOUS' : decision === 'REJECTED' ? 'REJECTED' : 'PENDING');
      const mlAnomalyScore = fraudAssessment?.mlAnomalyScore ?? updateRes.mlAnomalyScore ?? null;
      const mlAnomalyLabel = fraudAssessment?.mlAnomalyLabel ?? updateRes.mlAnomalyLabel ?? null;
      const serverMessage = typeof updateRes.message === 'string' && updateRes.message.trim() ? updateRes.message.trim() : null;

      apiClient.invalidateCache(['/api/student/attendance/history', '/api/student/dashboard', '/api/student/attendance/calendar']);

      const statusMessage = serverMessage || (
        attendanceStatus === 'ALREADY_MARKED'
          ? 'Attendance has already been recorded for this session.'
          : attendanceStatus === 'SESSION_EXPIRED'
          ? 'This attendance session has expired and can no longer accept submissions.'
          : attendanceStatus === 'ABSENT'
          ? 'Attendance was recorded as ABSENT.'
          : decision === 'SAFE' && attendanceStatus === 'PRESENT'
          ? 'Multi-factor verification complete. Attendance recorded as PRESENT.'
          : decision === 'SUSPICIOUS'
          ? 'Attendance flagged as SUSPICIOUS for faculty review.'
          : decision === 'PENDING'
          ? 'Attendance verification is incomplete and remains PENDING.'
          : 'Attendance verification REJECTED by fraud security engine.'
      );

      return {
        attemptId: attemptId,
        status: decision,
        overallStatus: decision,
        finalAttendanceStatus: attendanceStatus,
        attendanceStatus: attendanceStatus,
        fraudStatus: decision,
        riskLevel: riskLevel,
        riskScore: fraudAssessment?.riskScore ?? null,
        rawQrStatus: rawQr,
        rawFaceStatus: rawFace,
        rawDeviceStatus: rawDevice,
        rawLocationStatus: rawLocation,
        mlAnomalyScore: mlAnomalyScore,
        mlAnomalyLabel: mlAnomalyLabel,
        failedStep: decision === 'REJECTED' ? (rawFace !== 'FACE_MATCH' ? 'FACE' : rawLocation !== 'LOCATION_VALID' ? 'LOCATION' : rawDevice !== 'DEVICE_RECOGNIZED' && rawDevice !== 'DEVICE_VALID' ? 'DEVICE' : 'QR') : null,
        verificationSummary: {
          qrStatus: rawQr === 'QR_VALID' ? 'VERIFIED' : rawQr === 'NOT_AVAILABLE' ? 'PENDING' : 'FAILED',
          faceStatus: rawFace === 'FACE_MATCH' ? 'VERIFIED' : ['NOT_AVAILABLE', 'SERVICE_UNAVAILABLE', 'VERIFICATION_UNAVAILABLE'].includes(rawFace) ? 'PENDING' : 'FAILED',
          locationStatus: rawLocation === 'LOCATION_VALID' ? 'VERIFIED' : ['NOT_AVAILABLE', 'LOCATION_UNCERTAIN', 'SERVICE_UNAVAILABLE', 'VERIFICATION_UNAVAILABLE'].includes(rawLocation) ? 'PENDING' : 'FAILED',
          deviceStatus: rawDevice === 'DEVICE_RECOGNIZED' || rawDevice === 'DEVICE_VALID' ? 'VERIFIED' : rawDevice === 'NEW_DEVICE' ? 'SUSPICIOUS' : ['NOT_AVAILABLE', 'SERVICE_UNAVAILABLE'].includes(rawDevice) ? 'PENDING' : 'FAILED',
        },
        message: statusMessage,
      };
    } catch (err) {
      console.error('Final decision evaluation error:', err);
      const message = err?.response?.data?.message || err?.message || 'Attendance analysis failed on backend. Please retry.';
      const wrapped = new Error(message);
      wrapped.status = err?.status || err?.response?.status || null;
      throw wrapped;
    }
  },
};
