import { apiClient } from './apiClient';
import { bumpAuthSessionGeneration } from '../utils/authSession';

export const studentService = {
  async getStudentProfile(options = {}) {
    const s = await apiClient.getCached('/api/student/profile', {
      staleTimeMs: apiClient.CACHE_TTL.PROFILE,
      forceRefresh: options.forceRefresh,
      signal: options.signal,
    });
    if (!s) return null;
    const isFaceDone = s.faceRegistered === true || s.faceEnrollmentStatus === 'COMPLETED' || s.faceEnrollmentStatus === 'REGISTERED';
    const isDeviceDone = s.deviceRegistered === true || s.deviceEnrollmentStatus === 'COMPLETED' || s.deviceEnrollmentStatus === 'REGISTERED';
    const rawSemester = s.semester ?? s.year ?? '';
    return {
      id: String(s.id),
      rollNumber: s.studentId || s.rollNumber || '',
      name: s.fullName || s.name || '',
      email: s.email || '',
      department: s.department || '',
      semester: rawSemester !== '' ? String(rawSemester) : '',
      section: s.section || '',
      status: s.status || 'ACTIVE',
      enrollmentStatus: s.enrollmentStatus || 'PENDING',
      faceEnrollmentStatus: s.faceEnrollmentStatus || 'PENDING',
      deviceEnrollmentStatus: s.deviceEnrollmentStatus || 'PENDING',
      faceRegistered: isFaceDone,
      deviceRegistered: isDeviceDone,
    };
  },

  async getStudentAttendanceSummary() {
    try {
      const history = await this.getStudentAttendanceHistory();
      const live = await this.getStudentLiveSessions();
      const attended = history.filter(r => r.attendanceStatus === 'PRESENT').length;
      const total = history.length;
      return {
        attendancePercentage: total > 0 ? Math.round((attended / total) * 100) : 0,
        classesAttended: attended,
        classesMissed: total - attended,
        activeSessionsCount: live.length,
      };
    } catch {
      return {
        attendancePercentage: 0,
        classesAttended: 0,
        classesMissed: 0,
        activeSessionsCount: 0,
      };
    }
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
        date: s.sessionDate || '',
        sessionDate: s.sessionDate || '',
        startTime: s.startTime || '',
        endTime: s.endTime || '',
        startAt: s.startAt || undefined,
        endAt: s.endAt || undefined,
        allowedRadiusMeters: s.allowedRadiusMeters ?? undefined,
        status: s.status || 'LIVE',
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

  async getStudentAttendanceHistory(options = {}) {
    const { throwOnError = false, signal, forceRefresh = false } = options;
    try {
      const list = await apiClient.getCached('/api/student/attendance/history', {
        staleTimeMs: apiClient.CACHE_TTL.HISTORY,
        forceRefresh,
        signal,
      });
      return (list || []).map(r => {
        const attendanceStatus = r.attendanceStatus || 'PENDING';
        const attemptId = r.verificationAttemptId || null;
        const explicitVerif = r.verificationStatus && !['NOT_AVAILABLE', 'PENDING'].includes(String(r.verificationStatus).toUpperCase())
          ? r.verificationStatus
          : null;
        let verificationStatus = r.verificationStatus || 'PENDING';
        if (explicitVerif) {
          verificationStatus = explicitVerif;
        } else if (attendanceStatus.toUpperCase() === 'ABSENT' && !attemptId) {
          verificationStatus = 'NOT_ATTEMPTED';
        } else if (attendanceStatus.toUpperCase() === 'PRESENT') {
          verificationStatus = 'VERIFIED';
        }
        return {
          id: String(r.id),
          sessionId: r.sessionId || '',
          verificationAttemptId: attemptId,
          studentId: String(r.studentUserId || ''),
          studentName: '',
          rollNumber: '',
          subjectCode: r.subjectCode || r.sessionId || '',
          subjectName: r.subjectName || r.subjectCode || 'Class Session',
          facultyName: r.facultyName || null,
          date: r.date || (r.markedAt ? r.markedAt.split('T')[0] : ''),
          time: r.time || (r.markedAt ? r.markedAt.split('T')[1]?.substring(0, 5) : ''),
          timestamp: r.markedAt || '',
          status: attendanceStatus,
          attendanceStatus,
          verificationStatus,
          fraudStatus: r.fraudStatus || r.decision || (attendanceStatus.toUpperCase() === 'ABSENT' ? 'ABSENT' : 'PENDING'),
          verificationMethod: attemptId ? 'QR_CODE' : 'NONE',
          fraudScore: null,
          decision: r.decision || 'PENDING',
        };
      });
    } catch (err) {
      if (err?.name === 'AbortError' || throwOnError) {
        throw err;
      }
      return [];
    }
  },

  async getStudentAttendanceById(id) {
    const history = await this.getStudentAttendanceHistory();
    return history.find(h => h.id === id) || null;
  },

  async changePassword(currentPassword, newPassword) {
    try {
      const res = await apiClient.put('/api/auth/password', { currentPassword, newPassword });
      if (res?.accessToken) {
        bumpAuthSessionGeneration();
        localStorage.setItem('smart_attendance_token', res.accessToken);
      }
      return { success: true, message: res.message || 'Password updated successfully' };
    } catch (err) {
      return { success: false, message: err.message || 'Failed to change password' };
    }
  },

  async startEnrollment() {
    return apiClient.post('/api/student/enrollment/start');
  },

  async getEnrollmentStatus(options = {}) {
    const res = await apiClient.getCached('/api/student/enrollment/status', {
      staleTimeMs: apiClient.CACHE_TTL.LIST,
      forceRefresh: options.forceRefresh,
      signal: options.signal,
    });
    return {
      personalDetailsCompleted: !!res?.personalDetailsConfirmed,
      faceEnrollmentCompleted: res?.faceEnrollmentStatus === 'COMPLETED',
      deviceRegistrationCompleted: res?.deviceEnrollmentStatus === 'COMPLETED',
      enrollmentCompleted: !!res?.enrollmentComplete || res?.enrollmentStatus === 'COMPLETED',
      enrollmentStatus: res?.enrollmentStatus || 'PENDING',
      faceEnrollmentStatus: res?.faceEnrollmentStatus || 'PENDING',
      deviceEnrollmentStatus: res?.deviceEnrollmentStatus || 'PENDING',
    };
  },

  async submitFaceEnrollment(imageFrameBase64, imageBlob) {
    try {
      let res;
      if (imageBlob) {
        const formData = new FormData();
        formData.append('file', imageBlob, 'face_capture.jpg');
        res = await apiClient.post('/api/student/face/enroll', formData);
      } else if (imageFrameBase64) {
        res = await apiClient.post('/api/student/face/enroll', { frame: imageFrameBase64 });
      } else {
        res = await apiClient.post('/api/student/face/enroll', { frame: '' });
      }
      apiClient.invalidateCache(['/api/student/enrollment/status', '/api/student/profile']);
      return {
        success: res.status === 'COMPLETED' || res.enrolled === true,
        message: res.message || 'Face biometric enrollment processed successfully.',
      };
    } catch (err) {
      const msg = err?.response?.data?.message || err?.message || 'Face processing service unavailable.';
      return { success: false, message: msg };
    }
  },

  async submitDeviceRegistration(deviceSignals) {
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
      apiClient.invalidateCache(['/api/student/enrollment/status', '/api/student/profile']);
      return {
        success: res.status === 'COMPLETED' || res.enrolled === true,
        message: res.message || 'Device registered successfully.',
      };
    } catch (err) {
      const msg = err?.response?.data?.message || err?.message || 'Failed to submit device registration.';
      return { success: false, message: msg };
    }
  },

  async verifyLocation(sessionId, coords) {
    try {
      let lat = coords?.latitude;
      let lon = coords?.longitude;
      let acc = coords?.accuracy;
      let ts = coords?.timestamp;

      if (!lat || !lon) {
        const position = await new Promise((resolve, reject) => {
          if (typeof navigator === 'undefined' || !navigator.geolocation) {
            reject(new Error('LOCATION_UNAVAILABLE'));
            return;
          }
          navigator.geolocation.getCurrentPosition(resolve, reject, { timeout: 10000, enableHighAccuracy: true, maximumAge: 0 });
        });
        lat = position.coords.latitude;
        lon = position.coords.longitude;
        acc = position.coords.accuracy;
        ts = position.timestamp || Date.now();
      }

      const res = await apiClient.post('/api/student/location/verify', {
        sessionId,
        latitude: lat,
        longitude: lon,
        accuracy: acc ?? null,
        timestamp: ts ?? null,
      });

      return {
        success: res.verified === true || res.status === 'LOCATION_VALID',
        status: res.status || 'UNKNOWN',
        message: res.message || 'Location verification completed.',
      };
    } catch (err) {
      if (err?.message === 'LOCATION_UNAVAILABLE' || err?.code === 2) {
        return { success: false, status: 'LOCATION_UNAVAILABLE', message: 'Location services are unavailable on this browser.' };
      }
      if (err?.code === 1) {
        return { success: false, status: 'LOCATION_PERMISSION_DENIED', message: 'Location permission was denied.' };
      }
      const msg = err?.response?.data?.message || err?.message || 'Location verification failed.';
      const status = err?.response?.data?.status || 'INVALID_LOCATION';
      return { success: false, status: String(status), message: msg };
    }
  },

  async completeEnrollment() {
    return { success: true, message: 'Enrollment process status checked.' };
  },

  async submitFirstTimeEnrollment(payload) {
    try {
      await this.startEnrollment();
      await this.submitFaceEnrollment();
      await this.submitDeviceRegistration();
      return true;
    } catch {
      return false;
    }
  },
};
