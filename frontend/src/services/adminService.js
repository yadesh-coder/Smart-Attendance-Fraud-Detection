import { apiClient } from './apiClient';
import { bumpAuthSessionGeneration } from '../utils/authSession';

export const adminService = {
  // Dashboard APIs
  async getDashboardMetrics(options = {}) {
    return await apiClient.getCached('/api/admin/metrics', {
      staleTimeMs: apiClient.CACHE_TTL.DASHBOARD,
      forceRefresh: options.forceRefresh,
      signal: options.signal,
    });
  },

  async getRecentActivities(options = {}) {
    try {
      return await apiClient.getCached('/api/admin/activities', {
        staleTimeMs: apiClient.CACHE_TTL.FRAUD,
        forceRefresh: options.forceRefresh,
        signal: options.signal,
      });
    } catch {
      return [];
    }
  },

  // Faculty Management APIs (Connected to backend Faculty Service /api/admin/faculty)
  async getFacultyList(options = {}) {
    try {
      const list = await apiClient.getCached('/api/admin/faculty', {
        staleTimeMs: apiClient.CACHE_TTL.LIST,
        forceRefresh: options.forceRefresh,
        signal: options.signal,
      });
      return (list || []).map(f => ({
        id: String(f.id),
        userId: f.userId ?? null,
        employeeId: f.employeeId || '',
        name: f.fullName || f.name || '',
        email: f.email || '',
        department: f.department || '',
        designation: f.designation || 'Professor',
        status: f.status || 'ACTIVE',
        assignedSubjectsCount: typeof f.assignedSubjectsCount === 'number' ? f.assignedSubjectsCount : null,
        phone: f.phone || '',
      }));
    } catch {
      return [];
    }
  },

  async getFacultyById(id) {
    try {
      const f = await apiClient.get(`/api/admin/faculty/${id}`);
      if (!f) return null;
      return {
        id: String(f.id),
        userId: f.userId ?? null,
        employeeId: f.employeeId || '',
        name: f.fullName || f.name || '',
        email: f.email || '',
        department: f.department || '',
        designation: f.designation || 'Professor',
        status: f.status || 'ACTIVE',
        assignedSubjectsCount: typeof f.assignedSubjectsCount === 'number' ? f.assignedSubjectsCount : null,
        phone: f.phone || '',
      };
    } catch {
      return null;
    }
  },

  async addFaculty(data) {
    if (!data.password || String(data.password).trim().length < 6) {
      throw new Error('A valid initial password (at least 6 characters) is required to create a faculty account.');
    }
    const payload = {
      email: data.email,
      password: data.password,
      fullName: data.fullName || data.name || 'Faculty Member',
      employeeId: data.employeeId || `EMP${Math.floor(Math.random() * 10000)}`,
      department: data.department || 'Computer Science',
      designation: data.designation || 'Professor',
      phone: data.phone || '1234567890',
    };
    const f = await apiClient.post('/api/admin/faculty', payload);
    apiClient.invalidateCache(['/api/admin/faculty', '/api/admin/metrics', '/api/admin/activities']);
    return {
      id: String(f.id),
      employeeId: f.employeeId || '',
      name: f.fullName || f.name || '',
      email: f.email || '',
      department: f.department || '',
      designation: f.designation || 'Professor',
      status: f.status || 'ACTIVE',
      assignedSubjectsCount: typeof f.assignedSubjectsCount === 'number' ? f.assignedSubjectsCount : 0,
      phone: f.phone || '',
    };
  },

  async updateFaculty(id, data) {
    const f = await apiClient.put(`/api/admin/faculty/${id}`, data);
    apiClient.invalidateCache(['/api/admin/faculty', '/api/admin/metrics', '/api/admin/activities']);
    return {
      id: String(f.id),
      employeeId: f.employeeId || '',
      name: f.fullName || f.name || '',
      email: f.email || '',
      department: f.department || '',
      designation: f.designation || 'Professor',
      status: f.status || 'ACTIVE',
      assignedSubjectsCount: typeof f.assignedSubjectsCount === 'number' ? f.assignedSubjectsCount : null,
      phone: f.phone || '',
    };
  },

  async toggleFacultyStatus(id, newStatus) {
    try {
      await apiClient.put(`/api/admin/faculty/${id}/status`, { status: newStatus });
      apiClient.invalidateCache(['/api/admin/faculty', '/api/admin/metrics', '/api/admin/activities']);
      return true;
    } catch {
      return false;
    }
  },

  async removeFaculty(id) {
    try {
      const res = await apiClient.delete(`/api/admin/faculty/${id}`);
      apiClient.invalidateCache(['/api/admin/faculty', '/api/admin/metrics', '/api/admin/activities']);
      return { success: true, message: res?.message || 'Faculty member and associated faculty data removed successfully.' };
    } catch (err) {
      const msg = err?.data?.message || err?.response?.data?.message || err?.message || 'Failed to remove faculty member.';
      return { success: false, message: msg };
    }
  },

  // Student View APIs (Admin view)
  async getStudentList(options = {}) {
    try {
      const list = await apiClient.getCached('/api/admin/students', {
        staleTimeMs: apiClient.CACHE_TTL.LIST,
        forceRefresh: options.forceRefresh,
        signal: options.signal,
      });
      return (list || []).map(s => ({
        id: String(s.id),
        userId: s.userId ?? null,
        rollNumber: s.rollNumber || s.studentId || s.student_id || String(s.id),
        name: s.fullName || s.name || s.full_name || '',
        email: s.email || '',
        phone: s.phone || '',
        department: s.department || '',
        course: s.course || '',
        semester: Number(s.semester || s.academicYear || 1),
        section: s.section || 'A',
        faceRegistered: typeof s.faceRegistered === 'boolean' ? s.faceRegistered : null,
        deviceRegistered: typeof s.deviceRegistered === 'boolean' ? s.deviceRegistered : null,
        faceEnrollmentStatus: s.faceEnrollmentStatus || (s.faceRegistered === true ? 'COMPLETED' : s.faceRegistered === false ? 'PENDING' : 'UNAVAILABLE'),
        deviceEnrollmentStatus: s.deviceEnrollmentStatus || (s.deviceRegistered === true ? 'COMPLETED' : s.deviceRegistered === false ? 'PENDING' : 'UNAVAILABLE'),
        enrollmentStatus: s.enrollmentStatus || 'PENDING',
        status: s.status || 'ACTIVE',
      }));
    } catch {
      return [];
    }
  },

  async getStudentById(id) {
    const s = await apiClient.get(`/api/admin/students/${id}`);
    if (!s) return null;
    return {
      id: String(s.id),
      userId: s.userId ?? null,
      rollNumber: s.rollNumber || s.studentId || s.student_id || String(s.id),
      name: s.fullName || s.name || s.full_name || '',
      email: s.email || '',
      phone: s.phone || '',
      department: s.department || '',
      course: s.course || '',
      semester: Number(s.semester || s.academicYear || 1),
      section: s.section || 'A',
      faceRegistered: typeof s.faceRegistered === 'boolean' ? s.faceRegistered : null,
      deviceRegistered: typeof s.deviceRegistered === 'boolean' ? s.deviceRegistered : null,
      faceEnrollmentStatus: s.faceEnrollmentStatus || (s.faceRegistered === true ? 'COMPLETED' : s.faceRegistered === false ? 'PENDING' : 'UNAVAILABLE'),
      deviceEnrollmentStatus: s.deviceEnrollmentStatus || (s.deviceRegistered === true ? 'COMPLETED' : s.deviceRegistered === false ? 'PENDING' : 'UNAVAILABLE'),
      enrollmentStatus: s.enrollmentStatus || 'PENDING',
      status: s.status || 'ACTIVE',
    };
  },

  async addStudent(data) {
    if (!data.password || String(data.password).trim().length < 6) {
      throw new Error('An initial password of at least 6 characters is required.');
    }
    const payload = {
      email: String(data.email || '').trim().toLowerCase(),
      password: data.password,
      fullName: String(data.fullName || data.name || '').trim(),
      studentId: String(data.studentId || data.rollNumber || '').trim(),
      department: String(data.department || '').trim(),
      course: String(data.course || 'B.Tech').trim(),
      semester: String(data.semester || '1').trim(),
      section: String(data.section || 'A').trim().toUpperCase(),
      phone: data.phone ? String(data.phone).trim() : '',
      status: data.status || 'ACTIVE',
    };
    const s = await apiClient.post('/api/admin/students', payload);
    apiClient.invalidateCache(['/api/admin/students', '/api/admin/metrics', '/api/admin/activities']);
    return {
      id: String(s.id),
      userId: s.userId ?? null,
      rollNumber: s.rollNumber || s.studentId || String(s.id),
      name: s.fullName || s.name || '',
      email: s.email || '',
      phone: s.phone || '',
      department: s.department || '',
      course: s.course || '',
      semester: Number(s.semester || s.academicYear || 1),
      section: s.section || 'A',
      faceRegistered: typeof s.faceRegistered === 'boolean' ? s.faceRegistered : false,
      deviceRegistered: typeof s.deviceRegistered === 'boolean' ? s.deviceRegistered : false,
      faceEnrollmentStatus: s.faceEnrollmentStatus || 'PENDING',
      deviceEnrollmentStatus: s.deviceEnrollmentStatus || 'PENDING',
      enrollmentStatus: s.enrollmentStatus || 'PENDING',
      status: s.status || 'ACTIVE',
    };
  },

  async updateStudent(id, data) {
    const payload = {
      fullName: data.fullName ?? data.name,
      studentId: data.studentId ?? data.rollNumber,
      department: data.department,
      course: data.course,
      semester: data.semester !== undefined && data.semester !== '' ? String(data.semester) : undefined,
      section: data.section ? String(data.section).trim().toUpperCase() : undefined,
      phone: data.phone !== undefined ? String(data.phone).trim() : undefined,
      status: data.status,
    };
    const s = await apiClient.put(`/api/admin/students/${id}`, payload);
    apiClient.invalidateCache(['/api/admin/students', '/api/admin/metrics', '/api/admin/activities']);
    return {
      id: String(s.id),
      userId: s.userId ?? null,
      rollNumber: s.rollNumber || s.studentId || String(s.id),
      name: s.fullName || s.name || '',
      email: s.email || '',
      phone: s.phone || '',
      department: s.department || '',
      course: s.course || '',
      semester: Number(s.semester || s.academicYear || 1),
      section: s.section || 'A',
      faceRegistered: typeof s.faceRegistered === 'boolean' ? s.faceRegistered : null,
      deviceRegistered: typeof s.deviceRegistered === 'boolean' ? s.deviceRegistered : null,
      faceEnrollmentStatus: s.faceEnrollmentStatus || 'PENDING',
      deviceEnrollmentStatus: s.deviceEnrollmentStatus || 'PENDING',
      enrollmentStatus: s.enrollmentStatus || 'PENDING',
      status: s.status || 'ACTIVE',
    };
  },

  async setStudentStatus(id, status) {
    const res = await apiClient.put(`/api/admin/students/${id}/status`, { status });
    apiClient.invalidateCache(['/api/admin/students', '/api/admin/metrics', '/api/admin/activities']);
    return res;
  },

  async deleteStudent(id) {
    try {
      const res = await apiClient.delete(`/api/admin/students/${id}`);
      apiClient.invalidateCache(['/api/admin/students', '/api/admin/metrics', '/api/admin/activities']);
      return { success: true, message: res?.message || 'Student record removed successfully.' };
    } catch (err) {
      const msg = err?.data?.message || err?.response?.data?.message || err?.message || 'Failed to delete student record.';
      return { success: false, status: err?.status, message: msg };
    }
  },

  async resetUserPassword(userId, newPassword) {
    if (!userId) {
      throw new Error('User account ID is unavailable for password reset.');
    }
    const trimmed = String(newPassword || '');
    if (trimmed.length < 10 || trimmed.length > 128) {
      throw new Error('Temporary password must be between 10 and 128 characters.');
    }
    const res = await apiClient.post(`/api/admin/users/${userId}/reset-password`, { newPassword: trimmed });
    apiClient.invalidateCache(['/api/admin/activities']);
    return res;
  },

  async resetStudentDevice(studentId, reason) {
    const trimmed = String(reason || '').trim();
    if (trimmed.length < 5 || trimmed.length > 500) {
      throw new Error('Please provide a reset reason between 5 and 500 characters.');
    }
    const res = await apiClient.post(`/api/admin/students/${studentId}/device/reset`, { reason: trimmed });
    apiClient.invalidateCache(['/api/admin/students', '/api/admin/activities']);
    return res;
  },

  async getPlatformHealth() {
    try {
      return await apiClient.get('/api/ready');
    } catch (err) {
      if (err?.data && (err.data.status || err.data.mlServiceStatus)) {
        return err.data;
      }
      return {
        status: 'UNAVAILABLE',
        database: 'UNAVAILABLE',
        mlServiceStatus: err?.data?.isTimeout ? 'TIMEOUT' : 'UNAVAILABLE',
        mlFaceReady: false,
        mlAnomalyReady: false,
      };
    }
  },

  // Subject View & Management APIs (Admin)
  async getSubjectList(options = {}) {
    try {
      const list = await apiClient.getCached('/api/admin/subjects', {
        staleTimeMs: apiClient.CACHE_TTL.SUBJECTS,
        forceRefresh: options.forceRefresh,
        signal: options.signal,
      });
      return (list || []).map((s) => ({
        id: String(s.id),
        subjectId: s.subjectId || String(s.id),
        code: s.code || s.subjectCode || '',
        subjectCode: s.subjectCode || s.code || '',
        name: s.name || s.subjectName || '',
        subjectName: s.subjectName || s.name || '',
        department: s.department || '',
        course: s.course || 'B.Tech',
        academicYear: s.academicYear || '',
        semester: Number(s.semester || 1),
        section: s.section || 'A',
        facultyUserId: s.facultyUserId ?? null,
        assignedFacultyName: s.assignedFacultyName || s.facultyName || '',
        enrolledStudentsCount: typeof s.enrolledStudentsCount === 'number' ? s.enrolledStudentsCount : null,
        status: s.status || 'ACTIVE',
      }));
    } catch {
      return [];
    }
  },

  async getSubjectById(id) {
    try {
      const s = await apiClient.get(`/api/admin/subjects/${id}`);
      if (!s) return null;
      return {
        id: String(s.id),
        subjectId: s.subjectId || String(s.id),
        code: s.code || s.subjectCode || '',
        subjectCode: s.subjectCode || s.code || '',
        name: s.name || s.subjectName || '',
        subjectName: s.subjectName || s.name || '',
        department: s.department || '',
        course: s.course || 'B.Tech',
        academicYear: s.academicYear || '',
        semester: Number(s.semester || 1),
        section: s.section || 'A',
        facultyUserId: s.facultyUserId ?? null,
        assignedFacultyName: s.assignedFacultyName || s.facultyName || '',
        enrolledStudentsCount: typeof s.enrolledStudentsCount === 'number' ? s.enrolledStudentsCount : null,
        status: s.status || 'ACTIVE',
      };
    } catch {
      return null;
    }
  },

  async addSubject(data) {
    const payload = {
      subjectCode: String(data.subjectCode || data.code || '').trim().toUpperCase(),
      subjectName: String(data.subjectName || data.name || '').trim(),
      department: String(data.department || '').trim(),
      course: String(data.course || 'B.Tech').trim(),
      academicYear: data.academicYear ? String(data.academicYear).trim() : String(new Date().getFullYear()),
      semester: String(data.semester || '1').trim(),
      section: String(data.section || 'A').trim().toUpperCase(),
      facultyUserId: data.facultyUserId ? Number(data.facultyUserId) : null,
      status: data.status || 'ACTIVE',
    };
    const res = await apiClient.post('/api/admin/subjects', payload);
    apiClient.invalidateCache(['/api/admin/subjects', '/api/admin/faculty', '/api/admin/metrics', '/api/admin/activities']);
    return res;
  },

  async updateSubject(id, data) {
    const payload = {
      subjectCode: data.subjectCode || data.code ? String(data.subjectCode || data.code).trim().toUpperCase() : undefined,
      subjectName: data.subjectName || data.name ? String(data.subjectName || data.name).trim() : undefined,
      department: data.department,
      course: data.course,
      academicYear: data.academicYear,
      semester: data.semester !== undefined && data.semester !== '' ? String(data.semester) : undefined,
      section: data.section ? String(data.section).trim().toUpperCase() : undefined,
      facultyUserId: data.facultyUserId ? Number(data.facultyUserId) : undefined,
      status: data.status,
    };
    const res = await apiClient.put(`/api/admin/subjects/${id}`, payload);
    apiClient.invalidateCache(['/api/admin/subjects', '/api/admin/faculty', '/api/admin/metrics', '/api/admin/activities']);
    return res;
  },

  async deleteSubject(id) {
    try {
      const res = await apiClient.delete(`/api/admin/subjects/${id}`);
      apiClient.invalidateCache(['/api/admin/subjects', '/api/admin/faculty', '/api/admin/metrics', '/api/admin/activities']);
      return { success: true, message: res?.message || 'Subject removed successfully.' };
    } catch (err) {
      const msg = err?.data?.message || err?.response?.data?.message || err?.message || 'Failed to delete subject.';
      return { success: false, status: err?.status, message: msg };
    }
  },

  async assignFacultyToSubject(subjectId, facultyUserId) {
    const res = await apiClient.put(`/api/admin/subjects/${subjectId}/faculty`, {
      facultyUserId: Number(facultyUserId),
    });
    apiClient.invalidateCache(['/api/admin/subjects', '/api/admin/faculty', '/api/admin/activities']);
    return res;
  },

  async listSubjectEnrollments(subjectId) {
    return (await apiClient.get(`/api/admin/subjects/${subjectId}/students`)) || [];
  },

  async enrollStudentInSubject(subjectId, studentUserId) {
    const res = await apiClient.post(`/api/admin/subjects/${subjectId}/students`, {
      studentUserId: Number(studentUserId),
    });
    apiClient.invalidateCache(['/api/admin/subjects', '/api/admin/activities']);
    return res;
  },

  async unenrollStudentFromSubject(subjectId, studentUserId) {
    const res = await apiClient.delete(`/api/admin/subjects/${subjectId}/students/${studentUserId}`);
    apiClient.invalidateCache(['/api/admin/subjects', '/api/admin/activities']);
    return res;
  },

  // Fraud Monitoring APIs
  async getFraudAlerts(options = {}) {
    try {
      return await apiClient.getCached('/api/admin/fraud', {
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
      return await apiClient.get(`/api/admin/fraud/${id}`);
    } catch {
      return null;
    }
  },

  // Settings APIs
  async getSystemSettings(options = {}) {
    return await apiClient.getCached('/api/admin/settings', {
      staleTimeMs: apiClient.CACHE_TTL.SETTINGS,
      forceRefresh: options.forceRefresh,
      signal: options.signal,
    });
  },

  async updateSystemSettings(settings) {
    const res = await apiClient.put('/api/admin/settings', settings);
    apiClient.invalidateCache(['/api/admin/settings', '/api/admin/activities']);
    return res;
  },

  // Profile APIs
  async getAdminProfile(options = {}) {
    try {
      const res = await apiClient.getCached('/api/admin/profile', {
        staleTimeMs: apiClient.CACHE_TTL.PROFILE,
        forceRefresh: options.forceRefresh,
        signal: options.signal,
      });
      if (!res) return null;
      return {
        ...res,
        name: res.name ?? res.fullName ?? '',
        email: res.email ?? '',
        phone: res.phone ?? '',
      };
    } catch {
      return null;
    }
  },

  async updateAdminProfile(data) {
    const payload = {
      name: String(data?.name ?? '').trim(),
    };
    if (data && Object.prototype.hasOwnProperty.call(data, 'phone') && data.phone !== undefined) {
      payload.phone = data.phone === null ? null : String(data.phone).trim();
    }
    const res = await apiClient.put('/api/admin/profile', payload);
    apiClient.invalidateCache(['/api/admin/profile', '/api/admin/activities']);
    return {
      ...res,
      name: res?.name ?? res?.fullName ?? payload.name,
      email: res?.email ?? '',
      phone: res?.phone ?? '',
    };
  },

  async changePassword(oldPassword, newPassword) {
    const res = await apiClient.put('/api/auth/password', { currentPassword: oldPassword, newPassword });
    if (res?.accessToken) {
      bumpAuthSessionGeneration();
      localStorage.setItem('smart_attendance_token', res.accessToken);
    }
    return { success: true, message: res?.message || 'Password updated successfully.' };
  },

  // Department Management APIs
  async getDepartments(options = {}) {
    try {
      const res = await apiClient.getCached('/api/admin/departments', {
        staleTimeMs: apiClient.CACHE_TTL.DEPARTMENTS,
        forceRefresh: options.forceRefresh,
        signal: options.signal,
      });
      return (res || []).map(d => ({
        id: String(d.id),
        name: d.name || '',
        code: d.code || '',
        createdAt: d.createdAt || '',
      }));
    } catch {
      return [];
    }
  },

  async addDepartment(name, code) {
    const res = await apiClient.post('/api/admin/departments', { name, code });
    apiClient.invalidateCache(['/api/admin/departments', '/api/departments', '/api/admin/activities']);
    return {
      id: String(res.id),
      name: res.name || '',
      code: res.code || '',
    };
  },

  async deleteDepartment(id) {
    try {
      const res = await apiClient.delete(`/api/admin/departments/${id}`);
      apiClient.invalidateCache(['/api/admin/departments', '/api/departments', '/api/admin/activities']);
      return { success: true, message: res?.message || 'Department removed successfully.' };
    } catch (err) {
      const msg = err?.data?.message || err?.response?.data?.message || err?.message || 'Failed to remove department.';
      return { success: false, message: msg };
    }
  },
};
