import { apiClient } from './apiClient';
import { bumpAuthSessionGeneration } from '../utils/authSession';
import { isProductionMode } from '../utils/backendMode';

export const facultyService = {
  // Students Management (Faculty creates students)
  async getAssignedStudents(options = {}) {
    try {
      const res = await apiClient.getCached('/api/faculty/students', {
        staleTimeMs: apiClient.CACHE_TTL.LIST,
        forceRefresh: options.forceRefresh,
        signal: options.signal,
      });
      return (res || []).map(s => {
        const isFaceDone = s.faceRegistered === true || s.faceEnrollmentStatus === 'COMPLETED' || s.faceEnrollmentStatus === 'REGISTERED';
        const isDeviceDone = s.deviceRegistered === true || s.deviceEnrollmentStatus === 'COMPLETED' || s.deviceEnrollmentStatus === 'REGISTERED';
        return {
          id: String(s.id),
          rollNumber: s.studentId || s.rollNumber || '',
          name: s.fullName || s.name || '',
          email: s.email || '',
          department: s.department || '',
          semester: Number(s.year || s.semester || 1),
          section: s.section || '',
          status: s.status || 'ACTIVE',
          enrollmentStatus: s.enrollmentStatus || 'PENDING',
          faceEnrollmentStatus: s.faceEnrollmentStatus || 'PENDING',
          deviceEnrollmentStatus: s.deviceEnrollmentStatus || 'PENDING',
          faceRegistered: isFaceDone,
          deviceRegistered: isDeviceDone,
        };
      });
    } catch (err) {
      console.error('getAssignedStudents error:', err);
      throw err;
    }
  },

  async getStudentById(id) {
    try {
      const s = await apiClient.get(`/api/faculty/students/${id}`);
      if (!s) return null;
      const isFaceDone = s.faceRegistered === true || s.faceEnrollmentStatus === 'COMPLETED' || s.faceEnrollmentStatus === 'REGISTERED';
      const isDeviceDone = s.deviceRegistered === true || s.deviceEnrollmentStatus === 'COMPLETED' || s.deviceEnrollmentStatus === 'REGISTERED';
      return {
        id: String(s.id),
        rollNumber: s.studentId || s.rollNumber || '',
        name: s.fullName || s.name || '',
        email: s.email || '',
        department: s.department || '',
        semester: Number(s.year || s.semester || 1),
        section: s.section || '',
        status: s.status || 'ACTIVE',
        enrollmentStatus: s.enrollmentStatus || 'PENDING',
        faceEnrollmentStatus: s.faceEnrollmentStatus || 'PENDING',
        deviceEnrollmentStatus: s.deviceEnrollmentStatus || 'PENDING',
        faceRegistered: isFaceDone,
        deviceRegistered: isDeviceDone,
      };
    } catch {
      return null;
    }
  },

  async addStudent(studentData) {
    if (isProductionMode()) {
      throw new Error('Student account creation is managed by Administrators in production mode.');
    }
    if (!studentData.password || String(studentData.password).trim().length < 6) {
      throw new Error('A valid initial password (at least 6 characters) is required to create a student account.');
    }
    const payload = {
      email: studentData.email,
      password: studentData.password,
      fullName: studentData.fullName || studentData.name || 'Student Name',
      studentId: studentData.studentId || studentData.rollNumber || `STU${Math.floor(Math.random() * 10000)}`,
      phone: studentData.phone || '9876543210',
      department: studentData.department || 'Computer Science & Engineering',
      course: studentData.course || 'B.Tech',
      year: String(studentData.year || studentData.semester || 1),
      section: studentData.section || 'A',
    };
    const s = await apiClient.post('/api/faculty/students', payload);
    apiClient.invalidateCache(['/api/faculty/students', '/api/faculty/analytics']);
    return {
      id: String(s.id),
      rollNumber: s.studentId || s.rollNumber || '',
      name: s.fullName || s.name || '',
      email: s.email || '',
      department: s.department || '',
      semester: Number(s.year || 1),
      section: s.section || '',
      status: s.status || 'ACTIVE',
      enrollmentStatus: s.enrollmentStatus || 'PENDING',
    };
  },

  async updateStudent(id, studentData) {
    if (isProductionMode()) {
      throw new Error('Student record modification is managed by Administrators in production mode.');
    }
    try {
      const payload = {
        fullName: studentData.name,
        department: studentData.department,
        year: studentData.semester != null ? String(studentData.semester) : undefined,
        section: studentData.section,
        status: studentData.status,
      };
      const s = await apiClient.put(`/api/faculty/students/${id}`, payload);
      apiClient.invalidateCache(['/api/faculty/students', `/api/faculty/students/${id}`]);
      if (!s) return null;
      const isFaceDone = s.faceRegistered === true || s.faceEnrollmentStatus === 'COMPLETED' || s.faceEnrollmentStatus === 'REGISTERED';
      const isDeviceDone = s.deviceRegistered === true || s.deviceEnrollmentStatus === 'COMPLETED' || s.deviceEnrollmentStatus === 'REGISTERED';
      return {
        id: String(s.id),
        rollNumber: s.studentId || s.rollNumber || '',
        name: s.fullName || s.name || '',
        email: s.email || '',
        department: s.department || '',
        semester: Number(s.year || s.semester || 1),
        section: s.section || '',
        status: s.status || 'ACTIVE',
        enrollmentStatus: s.enrollmentStatus || 'PENDING',
        faceEnrollmentStatus: s.faceEnrollmentStatus || 'PENDING',
        deviceEnrollmentStatus: s.deviceEnrollmentStatus || 'PENDING',
        faceRegistered: isFaceDone,
        deviceRegistered: isDeviceDone,
      };
    } catch {
      return null;
    }
  },

  async deactivateStudent(id) {
    if (isProductionMode()) {
      throw new Error('Student deactivation is managed by Administrators in production mode.');
    }
    try {
      await apiClient.delete(`/api/faculty/students/${id}`);
      apiClient.invalidateCache(['/api/faculty/students', '/api/faculty/analytics']);
      return true;
    } catch {
      return false;
    }
  },

  // Subjects Management
  async getFacultySubjects(options = {}) {
    try {
      const list = await apiClient.getCached('/api/faculty/subjects', {
        staleTimeMs: apiClient.CACHE_TTL.SUBJECTS,
        forceRefresh: options.forceRefresh,
        signal: options.signal,
      });
      return (list || []).map(s => ({
        id: String(s.id),
        code: s.subjectCode || s.code || '',
        name: s.subjectName || s.name || '',
        department: s.department || '',
        semester: Number(s.semester || 1),
        section: s.section || '',
        subjectId: s.subjectId,
      }));
    } catch {
      return [];
    }
  },

  async getSubjectById(id) {
    try {
      const s = await apiClient.get(`/api/faculty/subjects/${id}`);
      if (!s) return null;
      return {
        id: String(s.id),
        code: s.subjectCode || s.code || '',
        name: s.subjectName || s.name || '',
        department: s.department || '',
        semester: Number(s.semester || 1),
        section: s.section || '',
        subjectId: s.subjectId,
      };
    } catch {
      return null;
    }
  },

  async addSubject(subjectData) {
    if (isProductionMode()) {
      throw new Error('Subject creation is managed by Administrators in production mode.');
    }
    const payload = {
      subjectCode: subjectData.subjectCode || subjectData.code || 'CS101',
      subjectName: subjectData.subjectName || subjectData.name || 'Subject Name',
      department: subjectData.department || 'Computer Science & Engineering',
      course: 'B.Tech',
      academicYear: '2025-2026',
      semester: String(subjectData.semester || 1),
      section: subjectData.section || '',
    };
    const res = await apiClient.post('/api/faculty/subjects', payload);
    apiClient.invalidateCache(['/api/faculty/subjects', '/api/subjects']);
    return {
      id: String(res.id),
      code: res.subjectCode || res.code || '',
      name: res.subjectName || res.name || '',
      department: res.department || '',
      semester: Number(res.semester || 1),
      section: res.section || '',
      subjectId: res.subjectId,
    };
  },

  async updateSubject(id, subjectData) {
    if (isProductionMode()) {
      throw new Error('Subject modification is managed by Administrators in production mode.');
    }
    try {
      const payload = {
        subjectCode: subjectData.subjectCode || subjectData.code,
        subjectName: subjectData.subjectName || subjectData.name,
        department: subjectData.department,
        semester: subjectData.semester ? String(subjectData.semester) : undefined,
        section: subjectData.section,
      };
      const res = await apiClient.put(`/api/faculty/subjects/${id}`, payload);
      apiClient.invalidateCache(['/api/faculty/subjects', `/api/faculty/subjects/${id}`, '/api/subjects']);
      if (!res) return null;
      return {
        id: String(res.id),
        code: res.subjectCode || res.code || '',
        name: res.subjectName || res.name || '',
        department: res.department || '',
        semester: Number(res.semester || 1),
        section: res.section || '',
        subjectId: res.subjectId,
      };
    } catch {
      return null;
    }
  },

  async deleteSubject(id) {
    if (isProductionMode()) {
      throw new Error('Subject deletion is managed by Administrators in production mode.');
    }
    try {
      await apiClient.delete(`/api/faculty/subjects/${id}`);
      apiClient.invalidateCache(['/api/faculty/subjects', '/api/subjects']);
      return true;
    } catch {
      return false;
    }
  },

  // Attendance Sessions
  async getFacultySessions(options = {}) {
    try {
      const list = await apiClient.getCached('/api/faculty/attendance/sessions', {
        staleTimeMs: apiClient.CACHE_TTL.SESSIONS_LIST,
        forceRefresh: options.forceRefresh,
        signal: options.signal,
      });
      return (list || []).map(s => ({
        id: String(s.id),
        sessionId: s.sessionId || String(s.id),
        subjectId: s.subjectId || '',
        subjectCode: s.subjectCode || s.subjectId || '',
        subjectName: s.subjectName || s.subjectId || '',
        facultyName: s.facultyName || '',
        department: s.department || '',
        semester: s.semester || '',
        section: s.section || '',
        date: s.sessionDate || '',
        sessionDate: s.sessionDate || '',
        startTime: s.startTime || '',
        endTime: s.endTime || '',
        startAt: s.startAt || undefined,
        endAt: s.endAt || undefined,
        serverNow: s.serverNow || undefined,
        remainingSeconds: s.remainingSeconds ?? undefined,
        secondsUntilStart: s.secondsUntilStart ?? undefined,
        allowedRadiusMeters: s.allowedRadiusMeters ?? undefined,
        locationSource: s.locationSource || undefined,
        locationAccuracyMeters: s.locationAccuracyMeters ?? undefined,
        latitude: s.latitude ?? undefined,
        longitude: s.longitude ?? undefined,
        status: String(s.status || 'SCHEDULED').toUpperCase(),
        qrData: s.qrToken || '',
        qrToken: s.qrToken || '',
        attendanceCode: s.attendanceCode,
        attendedCount: s.attendedCount ?? 0,
        absentCount: s.absentCount ?? 0,
        totalStudents: s.totalStudents ?? null,
        eligibleCountAvailable: s.eligibleCountAvailable ?? (s.totalStudents !== null && s.totalStudents !== undefined),
        qrIssuedAt: s.qrIssuedAt || undefined,
        qrExpiresAt: s.qrExpiresAt || undefined,
        qrRotationIntervalSeconds: s.qrRotationIntervalSeconds ?? undefined,
        qrRemainingSeconds: s.qrRemainingSeconds ?? undefined,
        createdAt: s.createdAt || '',
      }));
    } catch (err) {
      if (options.throwOnError || err?.name === 'AbortError') throw err;
      return [];
    }
  },

  async getSessionById(id, options = {}) {
    try {
      const s = await apiClient.get(`/api/faculty/attendance/sessions/${id}`, undefined, options.signal ? { signal: options.signal } : undefined);
      if (!s) return null;
      return {
        id: String(s.id),
        sessionId: s.sessionId || String(s.id),
        subjectId: s.subjectId || '',
        subjectCode: s.subjectCode || s.subjectId || '',
        subjectName: s.subjectName || s.subjectId || '',
        facultyName: s.facultyName || '',
        department: s.department || '',
        semester: s.semester || '',
        section: s.section || '',
        date: s.sessionDate || '',
        sessionDate: s.sessionDate || '',
        startTime: s.startTime || '',
        endTime: s.endTime || '',
        startAt: s.startAt || undefined,
        endAt: s.endAt || undefined,
        serverNow: s.serverNow || undefined,
        remainingSeconds: s.remainingSeconds ?? undefined,
        secondsUntilStart: s.secondsUntilStart ?? undefined,
        allowedRadiusMeters: s.allowedRadiusMeters ?? undefined,
        locationSource: s.locationSource || undefined,
        locationAccuracyMeters: s.locationAccuracyMeters ?? undefined,
        latitude: s.latitude ?? undefined,
        longitude: s.longitude ?? undefined,
        status: String(s.status || 'SCHEDULED').toUpperCase(),
        qrData: s.qrToken || '',
        qrToken: s.qrToken || '',
        attendanceCode: s.attendanceCode,
        attendedCount: s.attendedCount ?? 0,
        absentCount: s.absentCount ?? 0,
        totalStudents: s.totalStudents ?? null,
        eligibleCountAvailable: s.eligibleCountAvailable ?? (s.totalStudents !== null && s.totalStudents !== undefined),
        qrIssuedAt: s.qrIssuedAt || undefined,
        qrExpiresAt: s.qrExpiresAt || undefined,
        qrRotationIntervalSeconds: s.qrRotationIntervalSeconds ?? undefined,
        qrRemainingSeconds: s.qrRemainingSeconds ?? undefined,
        createdAt: s.createdAt || '',
      };
    } catch (err) {
      if (options.throwOnError || err?.name === 'AbortError') throw err;
      return null;
    }
  },

  async getSessionParticipants(id, options = {}) {
    try {
      const list = await apiClient.get(`/api/faculty/attendance/sessions/${id}/participants`, undefined, options.signal ? { signal: options.signal } : undefined);
      return (list || []).map(p => ({
        id: String(p.id),
        studentId: String(p.studentUserId || ''),
        studentName: p.studentName || 'Student',
        rollNumber: p.studentRollNumber || '',
        department: p.department || '',
        semester: p.semester || '',
        section: p.section || '',
        attendanceStatus: p.attendanceStatus || 'PRESENT',
        decision: p.decision || 'SAFE',
        time: p.time || (p.markedAt ? p.markedAt.split('T')[1]?.substring(0, 5) : ''),
        markedAt: p.markedAt || '',
      }));
    } catch (err) {
      if (options.throwOnError || err?.name === 'AbortError') throw err;
      return [];
    }
  },

  async getFacultyAttendanceReports(options = {}) {
    const reports = await apiClient.getCached('/api/faculty/attendance/reports', {
      staleTimeMs: apiClient.CACHE_TTL.REPORTS,
      forceRefresh: options.forceRefresh,
      signal: options.signal,
    });
    return reports || [];
  },

  async exportFacultyAttendanceReportsCsv() {
    return await apiClient.get('/api/faculty/reports/export', { Accept: 'text/csv' });
  },

  async createSession(sessionData) {
    const explicitDate = sessionData.sessionDate || sessionData.date;
    const localDateStr = () => {
      const d = new Date();
      return `${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, '0')}-${String(d.getDate()).padStart(2, '0')}`;
    };
    const payload = {
      subjectId: sessionData.subjectId || sessionData.subjectCode || 'SUB101',
      subjectCode: sessionData.subjectCode,
      subjectName: sessionData.subjectName,
      // When durationMinutes is used, omit sessionDate so the backend computes the authoritative IST date.
      ...(explicitDate
        ? { sessionDate: explicitDate }
        : (sessionData.durationMinutes ? {} : { sessionDate: localDateStr() })),
      startTime: sessionData.startTime,
      endTime: sessionData.endTime,
      durationMinutes: sessionData.durationMinutes,
      latitude: sessionData.latitude,
      longitude: sessionData.longitude,
      allowedRadiusMeters: sessionData.allowedRadiusMeters || 100.0,
      locationAccuracyMeters: sessionData.locationAccuracyMeters ?? null,
      locationTimestamp: sessionData.locationTimestamp,
      locationSource: sessionData.locationSource || 'BROWSER_GPS',
    };
    const s = await apiClient.post('/api/faculty/attendance/sessions', payload);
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
      attendanceCode: s.attendanceCode,
      qrIssuedAt: s.qrIssuedAt || undefined,
      qrExpiresAt: s.qrExpiresAt || undefined,
      qrRotationIntervalSeconds: s.qrRotationIntervalSeconds ?? undefined,
      qrRemainingSeconds: s.qrRemainingSeconds ?? undefined,
      serverNow: s.serverNow || undefined,
      createdAt: s.createdAt || '',
    };
  },

  async startSession(sessionId) {
    try {
      const s = await apiClient.post(`/api/faculty/attendance/sessions/${sessionId}/start`);
      apiClient.invalidateCache(['/api/faculty/attendance/sessions']);
      if (!s) return null;
      return {
        id: String(s.id),
        sessionId: s.sessionId || String(s.id),
        subjectCode: s.subjectCode || s.subjectId || '',
        subjectName: s.subjectName || s.subjectId || '',
        facultyName: s.facultyName || '',
        date: s.sessionDate || '',
        startTime: s.startTime || '',
        endTime: s.endTime || '',
        status: s.status || 'LIVE',
        qrData: s.qrToken || '',
        qrToken: s.qrToken || '',
        attendanceCode: s.attendanceCode,
        attendedCount: s.attendedCount ?? 0,
        totalStudents: s.totalStudents ?? null,
        eligibleCountAvailable: s.eligibleCountAvailable ?? (s.totalStudents !== null && s.totalStudents !== undefined),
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

  async closeSession(sessionId) {
    const res = await apiClient.post(`/api/faculty/attendance/sessions/${sessionId}/close`);
    apiClient.invalidateCache(['/api/faculty/attendance/sessions', '/api/faculty/attendance/reports', '/api/faculty/analytics']);
    return !!res;
  },

  async updateSession(sessionId, payload) {
    const s = await apiClient.put(`/api/faculty/attendance/sessions/${sessionId}`, payload);
    apiClient.invalidateCache(['/api/faculty/attendance/sessions', '/api/faculty/analytics']);
    return s;
  },

  async cancelSession(sessionId) {
    const s = await apiClient.post(`/api/faculty/attendance/sessions/${sessionId}/cancel`);
    apiClient.invalidateCache(['/api/faculty/attendance/sessions', '/api/faculty/attendance/reports', '/api/faculty/analytics']);
    return s;
  },

  async getSessionAttendanceRecords(sessionId) {
    try {
      return await apiClient.get(`/api/faculty/attendance/sessions/${sessionId}/attendance`);
    } catch {
      return [];
    }
  },

  // Fraud Alerts & Analytics
  async getFacultyFraudAlerts(options = {}) {
    try {
      return await apiClient.getCached('/api/faculty/fraud-alerts', {
        staleTimeMs: apiClient.CACHE_TTL.FRAUD,
        forceRefresh: options.forceRefresh,
        signal: options.signal,
      });
    } catch {
      return [];
    }
  },

  async getFraudAlertById(id) {
    try {
      return await apiClient.get(`/api/faculty/fraud-alerts/${id}`);
    } catch {
      return null;
    }
  },

  async getFacultyAnalytics(options = {}) {
    try {
      return await apiClient.getCached('/api/faculty/analytics', {
        staleTimeMs: apiClient.CACHE_TTL.ANALYTICS,
        forceRefresh: options.forceRefresh,
        signal: options.signal,
      });
    } catch {
      return { averageAttendanceRate: 0, totalClassesConducted: 0, totalFlaggedProxies: 0 };
    }
  },

  async getFacultyProfile(options = {}) {
    try {
      const res = await apiClient.getCached('/api/faculty/profile', {
        staleTimeMs: apiClient.CACHE_TTL.PROFILE,
        forceRefresh: options.forceRefresh,
        signal: options.signal,
      });
      if (!res) return null;
      return {
        name: res.fullName || res.name || '',
        email: res.email || '',
        phone: res.phone || '',
        department: res.department || '',
        designation: res.designation || '',
        employeeId: res.employeeId || 'FAC-8092',
      };
    } catch {
      return null;
    }
  },

  async updateFacultyProfile(data) {
    const payload = {
      fullName: (data.fullName ?? data.name ?? '').trim(),
      phone: data.phone != null ? String(data.phone).trim() : '',
    };
    const res = await apiClient.put('/api/faculty/profile', payload);
    return {
      name: res?.fullName || res?.name || payload.fullName,
      email: res?.email || data.email || '',
      phone: res?.phone ?? payload.phone,
      department: res?.department || '',
      designation: res?.designation || '',
      employeeId: res?.employeeId || '',
    };
  },

  async changePassword(currentPassword, newPassword) {
    const res = await apiClient.put('/api/auth/password', { currentPassword, newPassword });
    if (res?.accessToken) {
      bumpAuthSessionGeneration();
      localStorage.setItem('smart_attendance_token', res.accessToken);
    }
    return true;
  },

  async resetStudentDevice(studentId) {
    if (isProductionMode()) {
      throw new Error('Device resets require an Administrator (POST /api/admin/students/{id}/device/reset).');
    }
    return await apiClient.post(`/api/faculty/students/${studentId}/device/reset`);
  },
};
