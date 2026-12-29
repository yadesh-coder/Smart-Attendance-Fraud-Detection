import { apiClient } from './apiClient';

export const attendanceService = {
  async getSessions(options = {}) {
    try {
      const list = await apiClient.getCached('/api/faculty/attendance/sessions', {
        staleTimeMs: apiClient.CACHE_TTL.SESSIONS_LIST,
        forceRefresh: options.forceRefresh,
        signal: options.signal,
      });
      return (list || []).map(s => ({
        id: String(s.id),
        sessionId: s.sessionId || String(s.id),
        subjectCode: s.subjectCode || s.subjectId || '',
        subjectName: s.subjectName || s.subjectId || '',
        date: s.sessionDate || '',
        startTime: s.startTime || '',
        endTime: s.endTime || '',
        status: s.status || 'CREATED',
        qrData: s.qrToken || '',
        qrToken: s.qrToken || '',
        attendanceCode: s.attendanceCode || '',
        qrIssuedAt: s.qrIssuedAt || undefined,
        qrExpiresAt: s.qrExpiresAt || undefined,
        qrRotationIntervalSeconds: s.qrRotationIntervalSeconds ?? undefined,
        qrRemainingSeconds: s.qrRemainingSeconds ?? undefined,
        serverNow: s.serverNow || undefined,
        createdAt: s.createdAt || '',
      }));
    } catch {
      return [];
    }
  },

  async getSession(id) {
    try {
      let s = null;
      const userStr = localStorage.getItem('smart_attendance_user');
      const user = userStr ? JSON.parse(userStr) : null;
      const isFaculty = user?.role === 'FACULTY' || user?.role === 'ADMIN';

      if (isFaculty) {
        s = await apiClient.get(`/api/faculty/attendance/sessions/${id}`);
      } else {
        s = await apiClient.get(`/api/student/attendance/sessions/by-code/${id}`);
      }

      if (!s) return null;
      return {
        id: String(s.id),
        sessionId: s.sessionId || String(s.id),
        subjectCode: s.subjectCode || s.subjectId || '',
        subjectName: s.subjectName || s.subjectId || '',
        date: s.sessionDate || '',
        startTime: s.startTime || '',
        endTime: s.endTime || '',
        status: s.status || 'CREATED',
        qrData: s.qrToken || '',
        qrToken: s.qrToken || '',
        attendanceCode: s.attendanceCode || '',
        qrIssuedAt: s.qrIssuedAt || undefined,
        qrExpiresAt: s.qrExpiresAt || undefined,
        qrRotationIntervalSeconds: s.qrRotationIntervalSeconds ?? undefined,
        qrRemainingSeconds: s.qrRemainingSeconds ?? undefined,
        serverNow: s.serverNow || undefined,
        createdAt: s.createdAt || '',
      };
    } catch {
      return null;
    }
  },

  async createSession(payload) {
    const body = {
      subjectId: payload.subjectId || payload.subjectCode,
      subjectCode: payload.subjectCode,
      subjectName: payload.subjectName || payload.subjectCode,
      sessionDate: payload.sessionDate || payload.date,
      startTime: payload.startTime,
      endTime: payload.endTime,
      durationMinutes: payload.durationMinutes,
      latitude: payload.latitude,
      longitude: payload.longitude,
      allowedRadiusMeters: payload.allowedRadiusMeters || 100.0,
      locationAccuracyMeters: payload.locationAccuracyMeters ?? null,
      locationTimestamp: payload.locationTimestamp,
      locationSource: payload.locationSource || 'BROWSER_GPS',
    };
    const s = await apiClient.post('/api/faculty/attendance/sessions', body);
    apiClient.invalidateCache(['/api/faculty/attendance/sessions', '/api/faculty/analytics']);
    return {
      id: String(s.id),
      sessionId: s.sessionId || String(s.id),
      subjectCode: s.subjectCode || s.subjectId || '',
      subjectName: s.subjectName || s.subjectId || '',
      date: s.sessionDate || '',
      startTime: s.startTime || '',
      endTime: s.endTime || '',
      status: s.status || 'CREATED',
      qrData: s.qrToken || '',
      qrToken: s.qrToken || '',
      attendanceCode: s.attendanceCode || '',
      qrIssuedAt: s.qrIssuedAt || undefined,
      qrExpiresAt: s.qrExpiresAt || undefined,
      qrRotationIntervalSeconds: s.qrRotationIntervalSeconds ?? undefined,
      qrRemainingSeconds: s.qrRemainingSeconds ?? undefined,
      serverNow: s.serverNow || undefined,
      createdAt: s.createdAt || '',
    };
  },

  async startSession(id) {
    const s = await apiClient.post(`/api/faculty/attendance/sessions/${id}/start`);
    apiClient.invalidateCache(['/api/faculty/attendance/sessions']);
    return {
      success: true,
      sessionId: s.sessionId || String(s.id),
      sessionToken: s.qrToken || '',
      qrData: s.qrToken || '',
      qrIssuedAt: s.qrIssuedAt || undefined,
      expiresAt: s.qrExpiresAt || undefined,
      qrRotationIntervalSeconds: s.qrRotationIntervalSeconds ?? undefined,
      qrRemainingSeconds: s.qrRemainingSeconds ?? undefined,
      serverNow: s.serverNow || undefined,
      message: 'Session started successfully',
    };
  },

  async closeSession(id) {
    await apiClient.post(`/api/faculty/attendance/sessions/${id}/close`);
    apiClient.invalidateCache(['/api/faculty/attendance/sessions', '/api/faculty/attendance/reports', '/api/faculty/analytics']);
    return { success: true, message: 'Session closed' };
  },

  async validateSessionQR(sessionId, qrData) {
    const payload = { qrToken: qrData };
    if (sessionId && sessionId !== 'live-session-id') {
      payload.sessionId = sessionId;
    }
    const res = await apiClient.post('/api/student/attendance/verify-qr', payload);
    const isValid = res.qrStatus === 'QR_VALID';
    return {
      valid: isValid,
      status: isValid ? 'VALID' : (res.qrStatus || 'INVALID'),
      sessionId: res.sessionId || sessionId,
      verificationAttemptId: res.verificationAttemptId || res.attemptId,
      qrStatus: res.qrStatus,
      faceStatus: res.faceStatus,
      locationStatus: res.locationStatus,
      deviceStatus: res.deviceStatus,
      overallStatus: res.overallStatus,
      message: isValid ? 'QR validated successfully' : (res.message || 'Invalid attendance QR'),
    };
  },

  async getStudentLiveSessions(options = {}) {
    const { throwOnError = false, signal } = options;
    try {
      const list = await apiClient.get('/api/student/attendance/live-sessions', undefined, signal ? { signal } : undefined);
      return (list || []).map(s => ({
        id: String(s.id),
        sessionId: s.sessionId || String(s.id),
        subjectCode: s.subjectCode || s.subjectId || '',
        subjectName: s.subjectName || s.subjectId || '',
        facultyName: s.facultyName || '',
        date: s.sessionDate || '',
        sessionDate: s.sessionDate || '',
        startTime: s.startTime || '',
        endTime: s.endTime || '',
        startAt: s.startAt || undefined,
        endAt: s.endAt || undefined,
        serverNow: s.serverNow || undefined,
        remainingSeconds: s.remainingSeconds ?? undefined,
        allowedRadiusMeters: s.allowedRadiusMeters ?? undefined,
        status: String(s.status || 'LIVE').toUpperCase(),
        alreadySubmitted: !!s.alreadySubmitted,
        attendanceStatus: s.attendanceStatus || 'NOT_SUBMITTED',
        qrData: s.qrToken || '',
        qrExpiresAt: s.qrExpiresAt || undefined,
        createdAt: s.createdAt || '',
      }));
    } catch (err) {
      if (err?.name === 'AbortError' || throwOnError) {
        throw err;
      }
      return [];
    }
  },

  async getSessionAttendanceRecords(sessionId) {
    return [];
  },

  async markAttendance(payload) {
    return apiClient.post('/api/student/attendance/verify-qr', { qrToken: payload.qrData });
  },

  async getAttendanceResult(id) {
    return null;
  },

  async getVerificationResult(sessionId) {
    return null;
  },

  async getRiskAssessment(sessionId) {
    return { riskLevel: null, riskScore: null };
  },
};
