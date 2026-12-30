import {
  CACHE_TTL,
  clearQueryCache,
  getCacheUserScope,
  getCachedEntry,
  getInFlight,
  invalidateCachePrefixes,
  isCacheableEndpoint,
  setCachedEntry,
  setInFlight,
} from '../utils/queryCache';

import {
  getApiBaseUrl,
  getBackendMode,
  isCloudDemoMode,
  isDemoMockEnabled,
  isLoopbackUrl,
  isProductionMode,
  isValidHttpUrl,
} from '../utils/backendMode';
import {
  SESSION_EXPIRED_MESSAGE,
  emitSessionExpired,
  getAuthSessionGeneration,
  isJwtExpiredClientSide,
  shouldTriggerSessionExpiry,
} from '../utils/authSession';

const getBaseUrl = () => getApiBaseUrl();

const getToken = () => {
  return localStorage.getItem('smart_attendance_token');
};

export class ApiError extends Error {

  constructor(message, status, data) {
    super(message);
    this.name = 'ApiError';
    this.status = status;
    this.data = data;
  }
}

function getMockResponse(endpoint, method, body) {
  const cleanEndpoint = endpoint.toLowerCase();

  // Auth endpoints
  if (cleanEndpoint.includes('/api/auth/login')) {
    const email = (body?.email || '').toLowerCase();
    let mockRole = 'STUDENT';
    let mockName = 'Yadesh M';
    let mockEmail = body?.email || 'yadesh@college.edu';

    if (email.includes('admin')) {
      mockRole = 'ADMIN';
      mockName = 'System Administrator';
      mockEmail = 'admin@college.edu';
    } else if (email.includes('faculty') || email.includes('vishal') || email.includes('prof') || email.includes('teacher')) {
      mockRole = 'FACULTY';
      mockName = 'Dr. Sarah Connor';
      mockEmail = body?.email || 'faculty@college.edu';
    }

    const mockUser = {
      userId: mockRole === 'ADMIN' ? 1 : mockRole === 'FACULTY' ? 2 : 3,
      id: mockRole === 'ADMIN' ? 1 : mockRole === 'FACULTY' ? 2 : 3,
      email: mockEmail,
      role: mockRole,
      firstName: mockName.split(' ')[0],
      lastName: mockName.split(' ')[1] || 'User',
      name: mockName,
      fullName: mockName,
      department: 'Computer Science',
      semester: 6,
      section: 'A',
      status: 'ACTIVE',
      mustChangePassword: false,
    };

    const mockToken = `demo-token-${mockRole.toLowerCase()}`;
    localStorage.setItem('smart_attendance_token', mockToken);
    localStorage.setItem('smart_attendance_user', JSON.stringify(mockUser));

    return {
      user: mockUser,
      token: mockToken,
      accessToken: mockToken,
    };
  }

  if (cleanEndpoint.includes('/api/auth/me')) {
    const savedUser = localStorage.getItem('smart_attendance_user');
    if (savedUser) {
      try {
        return JSON.parse(savedUser);
      } catch {}
    }
    return {
      userId: 3,
      id: 3,
      email: 'yadesh@college.edu',
      role: 'STUDENT',
      firstName: 'Yadesh',
      lastName: 'M',
      fullName: 'Yadesh M',
      name: 'Yadesh M',
      department: 'Computer Science',
      semester: 6,
      section: 'A',
      status: 'ACTIVE',
    };
  }

  if (cleanEndpoint.includes('/api/auth/logout')) {
    localStorage.removeItem('smart_attendance_token');
    return { success: true, message: 'Logged out successfully' };
  }

  if (cleanEndpoint.includes('/api/auth/password')) {
    return { success: true, message: 'Password updated successfully' };
  }

  // Student Profile & Enrollment
  if (cleanEndpoint.includes('/api/student/profile') || cleanEndpoint.includes('/api/student/me')) {
    return {
      id: 3,
      studentId: 'STU1001',
      rollNumber: 'STU1001',
      fullName: 'Yadesh M',
      name: 'Yadesh M',
      email: 'yadesh@college.edu',
      department: 'Computer Science',
      semester: 6,
      year: 3,
      section: 'A',
      status: 'ACTIVE',
      enrollmentStatus: 'COMPLETED',
      faceEnrollmentStatus: 'COMPLETED',
      deviceEnrollmentStatus: 'COMPLETED',
      faceRegistered: true,
      deviceRegistered: true,
    };
  }

  if (cleanEndpoint.includes('/api/student/enrollment/status')) {
    return {
      personalDetailsCompleted: true,
      faceEnrollmentCompleted: true,
      deviceRegistrationCompleted: true,
      enrollmentCompleted: true,
      enrollmentStatus: 'COMPLETED',
      faceEnrollmentStatus: 'COMPLETED',
      deviceEnrollmentStatus: 'COMPLETED',
    };
  }

  if (cleanEndpoint.includes('/api/student/enrollment/start')) {
    return { success: true, status: 'IN_PROGRESS' };
  }

  // Student Live Sessions & Attendance History
  if (cleanEndpoint.includes('/api/student/attendance/live-sessions')) {
    const today = new Date().toISOString().split('T')[0];
    return [
      {
        id: 101,
        subjectId: 'CS601',
        subjectCode: 'CS601',
        subjectName: 'Machine Learning & AI',
        sessionDate: today,
        startTime: '10:00 AM',
        endTime: '11:00 AM',
        status: 'LIVE',
        qrToken: 'DEMO_QR_CS601_101',
        qrExpiresAt: new Date(Date.now() + 600000).toISOString(),
        createdAt: new Date().toISOString(),
      },
      {
        id: 102,
        subjectId: 'CS602',
        subjectCode: 'CS602',
        subjectName: 'Cloud Computing Architecture',
        sessionDate: today,
        startTime: '02:00 PM',
        endTime: '03:00 PM',
        status: 'SCHEDULED',
        qrToken: 'DEMO_QR_CS602_102',
        qrExpiresAt: new Date(Date.now() + 3600000).toISOString(),
        createdAt: new Date().toISOString(),
      },
    ];
  }

  if (cleanEndpoint.includes('/api/student/attendance/history')) {
    return [
      {
        id: 201,
        sessionId: 100,
        subjectCode: 'CS601',
        subjectName: 'Machine Learning & AI',
        sessionDate: '2026-09-23',
        status: 'PRESENT',
        attendanceStatus: 'PRESENT',
        verificationMethod: 'FACE_LOCATION_DEVICE',
        timestamp: '2026-09-23T10:04:12Z',
        fraudStatus: 'CLEAR',
      },
      {
        id: 202,
        sessionId: 99,
        subjectCode: 'CS602',
        subjectName: 'Cloud Computing Architecture',
        sessionDate: '2026-09-22',
        status: 'PRESENT',
        attendanceStatus: 'PRESENT',
        verificationMethod: 'FACE_LOCATION_DEVICE',
        timestamp: '2026-09-22T14:02:45Z',
        fraudStatus: 'CLEAR',
      },
      {
        id: 203,
        sessionId: 98,
        subjectCode: 'CS603',
        subjectName: 'Cyber Security & Cryptography',
        sessionDate: '2026-09-21',
        status: 'PRESENT',
        attendanceStatus: 'PRESENT',
        verificationMethod: 'FACE_LOCATION_DEVICE',
        timestamp: '2026-09-21T09:01:30Z',
        fraudStatus: 'CLEAR',
      },
      {
        id: 204,
        sessionId: 97,
        subjectCode: 'CS604',
        subjectName: 'Distributed Systems',
        sessionDate: '2026-09-20',
        status: 'ABSENT',
        attendanceStatus: 'ABSENT',
        verificationMethod: 'N/A',
        timestamp: '2026-09-20T11:00:00Z',
        fraudStatus: 'N/A',
      },
    ];
  }

  // Verification APIs
  if (cleanEndpoint.includes('/api/student/attendance/verify-qr') || cleanEndpoint.includes('/api/student/attendance/verify-code')) {
    return {
      success: true,
      verified: true,
      qrStatus: 'QR_VALID',
      sessionId: body?.sessionId || '101',
      subjectCode: 'CS601',
      subjectName: 'Machine Learning & AI',
      verificationAttemptId: 'ATT-DEMO-1001',
      attemptId: 'ATT-DEMO-1001',
      faceStatus: 'NOT_AVAILABLE',
      locationStatus: 'NOT_AVAILABLE',
      deviceStatus: 'NOT_AVAILABLE',
      overallStatus: 'PENDING',
      message: 'QR Code validated successfully (Demo Mode)',
    };
  }

  if (cleanEndpoint.includes('/api/student/face/verify') || cleanEndpoint.includes('/api/student/face/enroll')) {
    return {
      success: true,
      verified: true,
      isMatch: true,
      matchScore: 0.98,
      confidenceScore: 0.98,
      status: 'VERIFIED',
      rawStatus: 'FACE_MATCH',
      faceStatus: 'FACE_MATCH',
      statusMessage: 'Face verification successful (Demo Mode)',
      message: 'Face verified successfully',
    };
  }

  if (cleanEndpoint.includes('/api/student/device/enroll') || cleanEndpoint.includes('/api/student/device/verify')) {
    return {
      success: true,
      registered: true,
      isRecognized: true,
      status: 'VERIFIED',
      rawStatus: 'DEVICE_RECOGNIZED',
      deviceStatus: 'DEVICE_RECOGNIZED',
      deviceId: 'DEMO-DEV-8899',
      statusMessage: 'Device verified (Demo Mode)',
    };
  }

  if (cleanEndpoint.includes('/api/student/location/verify') || cleanEndpoint.includes('/api/student/attendance/location-status')) {
    return {
      success: true,
      insideGeofence: true,
      isWithinRange: true,
      status: 'VERIFIED',
      rawStatus: 'LOCATION_VALID',
      locationStatus: 'LOCATION_VALID',
      distanceMeters: 8.5,
      statusMessage: 'Location within classroom geofence (Demo Mode)',
    };
  }

  if (cleanEndpoint.includes('/api/ml/features/generate')) {
    return {
      anomalyScore: 0.04,
      mlAnomalyScore: 0.04,
      anomalyLabel: 'NORMAL',
      mlAnomalyLabel: 'NORMAL',
      featureVector: [0.98, 8.5, 1.0, 0.02],
    };
  }

  if (cleanEndpoint.includes('/api/fraud/assessments/')) {
    return {
      assessmentId: 'ASS-DEMO-1',
      attemptId: 'ATT-DEMO-1001',
      sessionId: '101',
      studentUserId: 3,
      qrStatus: 'QR_VALID',
      faceStatus: 'FACE_MATCH',
      deviceStatus: 'DEVICE_RECOGNIZED',
      locationStatus: 'LOCATION_VALID',
      riskLevel: 'LOW',
      decision: 'SAFE',
      overallStatus: 'SAFE',
      finalAttendanceStatus: 'PRESENT',
      attendanceStatus: 'PRESENT',
      fraudStatus: 'SAFE',
      riskScore: 5,
      triggeredRules: [],
      verificationSummary: {
        qrStatus: 'VERIFIED',
        faceStatus: 'VERIFIED',
        locationStatus: 'VERIFIED',
        deviceStatus: 'VERIFIED',
      },
      message: 'Attendance verified and safe!',
      createdAt: new Date().toISOString(),
    };
  }

  // Faculty APIs
  if (cleanEndpoint.includes('/api/faculty/profile')) {
    return {
      id: 2,
      facultyId: 'FAC201',
      fullName: 'Dr. Sarah Connor',
      name: 'Dr. Sarah Connor',
      email: 'faculty@college.edu',
      department: 'Computer Science',
      designation: 'Professor',
      phone: '+91 9876543210',
    };
  }

  if (cleanEndpoint.includes('/api/faculty/analytics')) {
    return {
      overallAttendanceRate: 88.4,
      totalSessionsConducted: 42,
      activeStudents: 120,
      totalFraudAlerts: 2,
      weeklyTrends: [
        { day: 'Mon', attendance: 92 },
        { day: 'Tue', attendance: 88 },
        { day: 'Wed', attendance: 85 },
        { day: 'Thu', attendance: 90 },
        { day: 'Fri', attendance: 82 },
      ],
    };
  }

  if (cleanEndpoint.includes('/api/faculty/students') || cleanEndpoint.includes('/api/admin/students')) {
    return [
      {
        id: 1,
        studentId: 'CS2026001',
        rollNumber: 'CS2026001',
        fullName: 'Alex Johnson',
        name: 'Alex Johnson',
        email: 'alex@college.edu',
        department: 'Computer Science',
        semester: 6,
        section: 'A',
        status: 'ACTIVE',
        faceRegistered: true,
        deviceRegistered: true,
        enrollmentStatus: 'COMPLETED',
      },
      {
        id: 2,
        studentId: 'CS2026002',
        rollNumber: 'CS2026002',
        fullName: 'Beatrix Potter',
        name: 'Beatrix Potter',
        email: 'beatrix@college.edu',
        department: 'Computer Science',
        semester: 6,
        section: 'A',
        status: 'ACTIVE',
        faceRegistered: true,
        deviceRegistered: true,
        enrollmentStatus: 'COMPLETED',
      },
      {
        id: 3,
        studentId: 'STU1001',
        rollNumber: 'STU1001',
        fullName: 'Yadesh M',
        name: 'Yadesh M',
        email: 'yadesh@college.edu',
        department: 'Computer Science',
        semester: 6,
        section: 'A',
        status: 'ACTIVE',
        faceRegistered: true,
        deviceRegistered: true,
        enrollmentStatus: 'COMPLETED',
      },
      {
        id: 4,
        studentId: 'CS2026004',
        rollNumber: 'CS2026004',
        fullName: 'David Miller',
        name: 'David Miller',
        email: 'david@college.edu',
        department: 'Computer Science',
        semester: 6,
        section: 'B',
        status: 'ACTIVE',
        faceRegistered: false,
        deviceRegistered: true,
        enrollmentStatus: 'PENDING',
      },
    ];
  }

  if (cleanEndpoint.includes('/api/faculty/subjects') || cleanEndpoint.includes('/api/admin/subjects') || cleanEndpoint.includes('/api/subjects')) {
    return [
      {
        id: 1,
        subjectCode: 'CS601',
        subjectName: 'Machine Learning & AI',
        department: 'Computer Science',
        semester: 6,
        credits: 4,
        enrolledStudentsCount: 45,
        assignedFacultyName: 'Dr. Sarah Connor',
      },
      {
        id: 2,
        subjectCode: 'CS602',
        subjectName: 'Cloud Computing Architecture',
        department: 'Computer Science',
        semester: 6,
        credits: 3,
        enrolledStudentsCount: 42,
        assignedFacultyName: 'Dr. Sarah Connor',
      },
      {
        id: 3,
        subjectCode: 'CS603',
        subjectName: 'Cyber Security & Cryptography',
        department: 'Computer Science',
        semester: 6,
        credits: 4,
        enrolledStudentsCount: 40,
        assignedFacultyName: 'Dr. Sarah Connor',
      },
    ];
  }

  if (cleanEndpoint.includes('/participants') || cleanEndpoint.includes('/attendance')) {
    return [
      {
        id: 1,
        studentUserId: 1,
        studentId: '1',
        studentName: 'Alex Johnson',
        rollNumber: 'CS2026001',
        status: 'PRESENT',
        attendanceStatus: 'PRESENT',
        verificationMethod: 'FACE_LOCATION_DEVICE',
        timestamp: '10:03:15 AM',
        confidenceScore: 0.96,
        fraudFlag: false,
      },
      {
        id: 2,
        studentUserId: 3,
        studentId: '3',
        studentName: 'Yadesh M',
        rollNumber: 'STU1001',
        status: 'PRESENT',
        attendanceStatus: 'PRESENT',
        verificationMethod: 'FACE_LOCATION_DEVICE',
        timestamp: '10:05:22 AM',
        confidenceScore: 0.98,
        fraudFlag: false,
      },
      {
        id: 3,
        studentUserId: 4,
        studentId: '4',
        studentName: 'David Miller',
        rollNumber: 'CS2026004',
        status: 'ABSENT',
        attendanceStatus: 'ABSENT',
        verificationMethod: 'N/A',
        timestamp: '-',
        confidenceScore: 0,
        fraudFlag: false,
      },
    ];
  }

  if (cleanEndpoint.includes('/api/faculty/attendance/sessions') || cleanEndpoint.includes('/api/admin/sessions')) {
    if (method === 'POST') {
      return {
        id: 105,
        subjectId: body?.subjectId || 'CS601',
        subjectCode: body?.subjectId || 'CS601',
        subjectName: 'Machine Learning & AI',
        sessionDate: new Date().toISOString().split('T')[0],
        startTime: '10:00 AM',
        endTime: '11:00 AM',
        status: 'LIVE',
        active: true,
        totalStudents: 45,
        presentCount: 0,
        absentCount: 45,
        flaggedCount: 0,
        qrToken: `DEMO_QR_${Date.now()}`,
        attendanceCode: '654321',
        message: 'Attendance session started (Demo Mode)',
      };
    }
    return [
      {
        id: 101,
        subjectId: 'CS601',
        subjectCode: 'CS601',
        subjectName: 'Machine Learning & AI',
        sessionDate: new Date().toISOString().split('T')[0],
        startTime: '10:00 AM',
        endTime: '11:00 AM',
        status: 'LIVE',
        active: true,
        totalStudents: 45,
        presentCount: 38,
        absentCount: 7,
        flaggedCount: 1,
        qrToken: 'DEMO_QR_CS601_101',
        attendanceCode: '789012',
      },
      {
        id: 100,
        subjectId: 'CS602',
        subjectCode: 'CS602',
        subjectName: 'Cloud Computing Architecture',
        sessionDate: '2026-09-23',
        startTime: '02:00 PM',
        endTime: '03:00 PM',
        status: 'COMPLETED',
        active: false,
        totalStudents: 42,
        presentCount: 40,
        absentCount: 2,
        flaggedCount: 0,
        qrToken: 'DEMO_QR_CS602_100',
        attendanceCode: '123456',
      },
    ];
  }

  // Fraud Monitoring
  if (cleanEndpoint.includes('/fraud')) {
    return [
      {
        id: '1',
        alertId: 'ALT-101',
        studentId: '5',
        studentName: 'Charlie Brown',
        rollNumber: 'CS2026005',
        subjectName: 'Machine Learning & AI',
        sessionDate: new Date().toISOString().split('T')[0],
        riskScore: 85,
        riskLevel: 'HIGH',
        reason: 'Location Spoofing Detected (GPS Mismatch)',
        status: 'OPEN',
        timestamp: new Date().toISOString(),
        deviceDetails: 'Android SDK 31',
        ipAddress: '192.168.1.45',
      },
      {
        id: '2',
        alertId: 'ALT-102',
        studentId: '6',
        studentName: 'Emma Watson',
        rollNumber: 'CS2026006',
        subjectName: 'Cloud Computing Architecture',
        sessionDate: '2026-09-23',
        riskScore: 65,
        riskLevel: 'MEDIUM',
        reason: 'Device Mismatch / Multiple Logins',
        status: 'RESOLVED',
        timestamp: '2026-09-23T14:15:00Z',
        deviceDetails: 'iPhone 13',
        ipAddress: '192.168.1.88',
      },
    ];
  }

  // Admin APIs
  if (cleanEndpoint.includes('/api/admin/faculty')) {
    return [
      {
        id: 2,
        employeeId: 'FAC201',
        fullName: 'Dr. Sarah Connor',
        name: 'Dr. Sarah Connor',
        email: 'faculty@college.edu',
        department: 'Computer Science',
        designation: 'Professor',
        status: 'ACTIVE',
        assignedSubjectsCount: 3,
        phone: '+91 9876543210',
      },
      {
        id: 5,
        employeeId: 'FAC202',
        fullName: 'Dr. Alan Turing',
        name: 'Dr. Alan Turing',
        email: 'turing@college.edu',
        department: 'Computer Science',
        designation: 'Associate Professor',
        status: 'ACTIVE',
        assignedSubjectsCount: 2,
        phone: '+91 9876543211',
      },
    ];
  }

  if (cleanEndpoint.includes('/departments')) {
    return [
      {
        id: 1,
        code: 'CS',
        name: 'Computer Science & Engineering',
        headOfDepartment: 'Dr. Alan Turing',
        studentCount: 180,
        facultyCount: 15,
      },
      {
        id: 2,
        code: 'EC',
        name: 'Electronics & Communication',
        headOfDepartment: 'Dr. Claude Shannon',
        studentCount: 150,
        facultyCount: 12,
      },
      {
        id: 3,
        code: 'ME',
        name: 'Mechanical Engineering',
        headOfDepartment: 'Dr. Nikola Tesla',
        studentCount: 120,
        facultyCount: 10,
      },
    ];
  }

  if (cleanEndpoint.includes('/api/admin/metrics') || cleanEndpoint.includes('/api/admin/stats')) {
    return {
      totalFaculty: 27,
      totalStudents: 450,
      totalSubjects: 36,
      fraudAlertsCount: 2,
      systemHealth: 'HEALTHY',
    };
  }

  if (cleanEndpoint.includes('/api/admin/activities')) {
    return [
      {
        id: '1',
        action: 'CREATE_FACULTY',
        target: 'Dr. Sarah Connor',
        timestamp: new Date().toISOString(),
        performedBy: 'System Administrator',
      },
      {
        id: '2',
        action: 'UPDATE_SETTINGS',
        target: 'Geofence Radius (50m)',
        timestamp: new Date().toISOString(),
        performedBy: 'System Administrator',
      },
    ];
  }

  if (cleanEndpoint.includes('/api/admin/settings')) {
    return {
      geoFencingRadiusMeters: 50,
      faceRecognitionThreshold: 0.85,
      qrCodeValiditySeconds: 60,
      effectiveQrRotationSeconds: 60,
      requireDeviceVerification: true,
      allowProxyAppeal: true,
      notifyOnCriticalFraud: true,
    };
  }

  // Default fallback for any other GET/POST/PUT/DELETE
  if (method === 'GET') {
    return [];
  }

  return {
    success: true,
    message: 'Operation successful (Demo Mode)',
    id: body?.id || String(Math.floor(Math.random() * 10000)),
    ...body,
  };
}

const DEFAULT_GET_TIMEOUT_MS = 12000;
const DEFAULT_MUTATION_TIMEOUT_MS = 15000;
const LONG_OP_TIMEOUT_MS = 30000;
const CLOUD_DEMO_TIMEOUT_MS = 35000;

function resolveTimeoutMs(endpoint, method, explicitTimeout) {
  if (typeof explicitTimeout === 'number' && explicitTimeout > 0) return explicitTimeout;
  if (isCloudDemoMode()) return CLOUD_DEMO_TIMEOUT_MS;
  const clean = String(endpoint || '').toLowerCase();
  if (clean.includes('/face/') || clean.includes('/ml/')) return LONG_OP_TIMEOUT_MS;
  if (isProductionMode()) return method === 'GET' ? 20000 : 25000;
  return method === 'GET' ? DEFAULT_GET_TIMEOUT_MS : DEFAULT_MUTATION_TIMEOUT_MS;
}

function buildTimedSignal(externalSignal, timeoutMs) {
  const controller = new AbortController();
  let timedOut = false;
  const timer = setTimeout(() => {
    timedOut = true;
    controller.abort();
  }, timeoutMs);

  const onExternalAbort = () => controller.abort();
  if (externalSignal) {
    if (externalSignal.aborted) {
      clearTimeout(timer);
      controller.abort();
    } else {
      externalSignal.addEventListener('abort', onExternalAbort, { once: true });
    }
  }

  return {
    signal: controller.signal,
    wasTimeout: () => timedOut,
    cleanup: () => {
      clearTimeout(timer);
      if (externalSignal) {
        externalSignal.removeEventListener('abort', onExternalAbort);
      }
    },
  };
}

async function request(
  endpoint,
  options = {},
  attempt = 0
) {
  const baseUrl = getBaseUrl();
  const cleanEndpoint = endpoint.startsWith('/') ? endpoint : `/${endpoint}`;
  const url = `${baseUrl}${cleanEndpoint}`;

  if (isProductionMode() && cleanEndpoint.startsWith('/api/')) {
    if (!baseUrl || !isValidHttpUrl(baseUrl)) {
      throw new ApiError(
        'Production backend URL is missing or invalid. Please configure VITE_API_BASE_URL.',
        503,
        { backendUnavailable: true, code: 'PRODUCTION_CONFIG_ERROR' }
      );
    }
    const browserHost = typeof window !== 'undefined' ? window.location.hostname.toLowerCase() : '';
    const isBrowserLocal = browserHost === 'localhost' || browserHost === '127.0.0.1' || browserHost === '::1';
    if (!isBrowserLocal && isLoopbackUrl(baseUrl)) {
      throw new ApiError(
        'Production builds cannot fall back to a localhost backend URL.',
        503,
        { backendUnavailable: true, code: 'PRODUCTION_LOCALHOST_FORBIDDEN' }
      );
    }
  }

  const isPublicOffline =
    getBackendMode() === 'public' && !baseUrl;
  if (isPublicOffline && cleanEndpoint.startsWith('/api/')) {
    throw new ApiError(
      'Backend service is currently offline for this public preview. Live authentication and attendance verification are available only during scheduled demonstrations.',
      503,
      { backendUnavailable: true }
    );
  }

  const isCloudDemoUnconfigured =
    isCloudDemoMode() && !baseUrl;
  if (isCloudDemoUnconfigured && cleanEndpoint.startsWith('/api/')) {
    throw new ApiError(
      'Cloud demonstration API URL is not configured. Available during a live demonstration.',
      503,
      { backendUnavailable: true, code: 'DEMO_FEATURE_UNAVAILABLE' }
    );
  }

  const method = (options.method || 'GET').toUpperCase();
  // Demo mode is strictly opt-in via build-time flag and NEVER enabled in production or on API errors.
  if (isDemoMockEnabled()) {
    console.warn(`[Demo Mode] Returning isolated mock response for ${method} ${cleanEndpoint}.`);
    let parsedBody;
    if (typeof options.body === 'string') {
      try { parsedBody = JSON.parse(options.body); } catch {}
    }
    return getMockResponse(cleanEndpoint, method, parsedBody);
  }
  const timeoutMs = resolveTimeoutMs(cleanEndpoint, method, options.timeoutMs);
  const { signal: combinedSignal, wasTimeout, cleanup } = buildTimedSignal(options.signal, timeoutMs);

  const { timeoutMs: _t, signal: _s, ...fetchOptions } = options;
  const requestToken = getToken();
  const sessionGenAtStart = getAuthSessionGeneration();
  const isLoginOrLogout =
    cleanEndpoint.startsWith('/api/auth/login') || cleanEndpoint.startsWith('/api/auth/logout');

  // Proactive UX check: avoid sending protected requests with an already-expired JWT.
  if (
    requestToken &&
    !isLoginOrLogout &&
    cleanEndpoint.startsWith('/api/') &&
    isJwtExpiredClientSide(requestToken)
  ) {
    cleanup();
    if (requestToken === getToken() && sessionGenAtStart === getAuthSessionGeneration()) {
      emitSessionExpired({
        reason: 'TOKEN_EXPIRED',
        message: SESSION_EXPIRED_MESSAGE,
        generation: sessionGenAtStart,
      });
    }
    throw new ApiError(SESSION_EXPIRED_MESSAGE, 401, {
      code: 'TOKEN_EXPIRED',
      sessionExpired: true,
    });
  }

  try {
    const headers = {
      ...(fetchOptions.headers),
    };

    if (!(fetchOptions.body instanceof FormData)) {
      headers['Content-Type'] = 'application/json';
    }

    if (requestToken) {
      headers['Authorization'] = `Bearer ${requestToken}`;
    }

    const response = await fetch(url, {
      ...fetchOptions,
      method,
      headers,
      signal: combinedSignal,
    });

    if (!response.ok) {
      // Retry at most once for idempotent GET on transient gateway errors.
      if (method === 'GET' && attempt === 0 && [502, 503, 504].includes(response.status) && !options.signal?.aborted) {
        cleanup();
        await new Promise((r) => setTimeout(r, 350));
        return request(endpoint, options, attempt + 1);
      }

      let errorMessage = `HTTP Error ${response.status}`;
      let responseData = null;

      try {
        responseData = await response.json();
        if (responseData && typeof responseData.message === 'string') {
          errorMessage = responseData.message;
        }
      } catch {
        // Body is not JSON
      }

      const contentType = response.headers.get('content-type') || '';
      const isStaticHostApiFallback =
        cleanEndpoint.startsWith('/api/') &&
        [404, 405].includes(response.status) &&
        !contentType.includes('application/json') &&
        !baseUrl;
      if (isStaticHostApiFallback) {
        throw new ApiError(
          'Backend service is currently unavailable. Please try again during a scheduled live demonstration.',
          503,
          { backendUnavailable: true }
        );
      }

      switch (response.status) {
        case 400: errorMessage = errorMessage || 'Bad Request'; break;
        case 401: errorMessage = errorMessage || 'Unauthorized access'; break;
        case 403: errorMessage = errorMessage || 'Access forbidden'; break;
        case 404: errorMessage = errorMessage || 'Resource not found'; break;
        case 409: errorMessage = errorMessage || 'Resource conflict'; break;
        case 422: errorMessage = errorMessage || 'Unprocessable entity'; break;
        case 429: errorMessage = responseData?.message || 'Too many requests. Please wait a moment and try again.'; break;
        case 500: errorMessage = errorMessage || 'Internal server error'; break;
        case 503: errorMessage = errorMessage || 'Service unavailable'; break;
      }

      const expiryCheck = shouldTriggerSessionExpiry({
        endpoint: cleanEndpoint,
        httpStatus: response.status,
        code: responseData?.code,
        hasToken: Boolean(requestToken),
      });
      if (
        expiryCheck.expired &&
        requestToken === getToken() &&
        sessionGenAtStart === getAuthSessionGeneration()
      ) {
        emitSessionExpired({
          reason: expiryCheck.reason,
          message: expiryCheck.message,
          generation: sessionGenAtStart,
        });
      }

      throw new ApiError(errorMessage, response.status, responseData);
    }

    if (response.status === 204) {
      return {};
    }

    const contentType = response.headers.get('content-type');
    if (contentType && contentType.includes('application/json')) {
      return (await response.json());
    }

    return (await response.text());
  } catch (err) {
    if (wasTimeout()) {
      throw new ApiError('Request timed out. The server took too long to respond.', 408, { isTimeout: true });
    }
    if (err?.name === 'AbortError') {
      throw err;
    }
    // Retry at most once for idempotent GET on transient network failure.
    if (method === 'GET' && attempt === 0 && !options.signal?.aborted && !(err instanceof ApiError)) {
      cleanup();
      await new Promise((r) => setTimeout(r, 350));
      return request(endpoint, options, attempt + 1);
    }
    if (!(err instanceof ApiError) && err instanceof TypeError) {
      throw new ApiError(
        'Unable to reach the backend service. Please verify that the live demonstration backend is running.',
        503,
        { backendUnavailable: true }
      );
    }
    throw err;
  } finally {
    cleanup();
  }
}

export const apiClient = {
  CACHE_TTL,
  invalidateCache: invalidateCachePrefixes,
  clearCache: clearQueryCache,

  get: (endpoint, headers, extraOptions) =>
    request(endpoint, { method: 'GET', headers, ...(extraOptions || {}) }),

  getCached: async (endpoint, options = {}) => {
    const cleanEndpoint = endpoint.startsWith('/') ? endpoint : `/${endpoint}`;
    const {
      staleTimeMs = CACHE_TTL.DASHBOARD,
      headers,
      signal,
      forceRefresh = false,
      timeoutMs,
    } = options;

    if (!isCacheableEndpoint(cleanEndpoint)) {
      return request(cleanEndpoint, { method: 'GET', headers, signal, timeoutMs });
    }

    const entry = !forceRefresh ? getCachedEntry(cleanEndpoint) : null;
    if (entry) {
      const age = Date.now() - entry.updatedAt;
      if (age < entry.staleTimeMs) {
        return entry.data;
      }
      // Stale-while-revalidate: return cached value immediately and refresh in background.
      if (!getInFlight(cleanEndpoint)) {
        const scopeAtStart = getCacheUserScope();
        const bgPromise = request(cleanEndpoint, { method: 'GET', headers, timeoutMs })
          .then((fresh) => {
            if (getCacheUserScope() === scopeAtStart) {
              setCachedEntry(cleanEndpoint, fresh, staleTimeMs);
            }
            return fresh;
          })
          .catch(() => {});
        setInFlight(cleanEndpoint, bgPromise);
      }
      return entry.data;
    }

    const existing = getInFlight(cleanEndpoint);
    if (existing && !signal) {
      return existing;
    }

    const scopeAtStart = getCacheUserScope();
    const promise = request(cleanEndpoint, { method: 'GET', headers, signal, timeoutMs }).then((data) => {
      if (getCacheUserScope() === scopeAtStart) {
        setCachedEntry(cleanEndpoint, data, staleTimeMs);
      }
      return data;
    });
    if (!signal) {
      return setInFlight(cleanEndpoint, promise);
    }
    return promise;
  },

  post: (endpoint, body, headers) =>
    request(endpoint, {
      method: 'POST',
      body: body instanceof FormData ? body : body !== undefined ? JSON.stringify(body) : undefined,
      headers,
    }),

  put: (endpoint, body, headers) =>
    request(endpoint, {
      method: 'PUT',
      body: body instanceof FormData ? body : body !== undefined ? JSON.stringify(body) : undefined,
      headers,
    }),

  patch: (endpoint, body, headers) =>
    request(endpoint, {
      method: 'PATCH',
      body: body instanceof FormData ? body : body !== undefined ? JSON.stringify(body) : undefined,
      headers,
    }),

  delete: (endpoint, headers) =>
    request(endpoint, { method: 'DELETE', headers }),
};
