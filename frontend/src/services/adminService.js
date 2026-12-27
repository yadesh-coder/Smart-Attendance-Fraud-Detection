import { apiClient } from './apiClient';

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
      await apiClient.put(`/api/admin/faculty/${id}`, { status: newStatus });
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
      const msg = err?.response?.data?.message || err?.message || 'Failed to remove faculty member.';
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

  // Subject View APIs (Admin view)
  async getSubjectList(options = {}) {
    try {
      return await apiClient.getCached('/api/admin/subjects', {
        staleTimeMs: apiClient.CACHE_TTL.SUBJECTS,
        forceRefresh: options.forceRefresh,
        signal: options.signal,
      });
    } catch {
      return [];
    }
  },

  async getSubjectById(id) {
    try {
      return await apiClient.get(`/api/admin/subjects/${id}`);
    } catch {
      return null;
    }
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
      return await apiClient.getCached('/api/admin/profile', {
        staleTimeMs: apiClient.CACHE_TTL.PROFILE,
        forceRefresh: options.forceRefresh,
        signal: options.signal,
      });
    } catch {
      return null;
    }
  },

  async updateAdminProfile(data) {
    try {
      await apiClient.put('/api/admin/profile', data);
      apiClient.invalidateCache(['/api/admin/profile', '/api/admin/activities']);
      return true;
    } catch {
      return false;
    }
  },

  async changePassword(oldPassword, newPassword) {
    try {
      const res = await apiClient.put('/api/auth/password', { currentPassword: oldPassword, newPassword });
      if (res?.accessToken) {
        localStorage.setItem('smart_attendance_token', res.accessToken);
      }
      return true;
    } catch {
      return false;
    }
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
      const msg = err?.response?.data?.message || err?.message || 'Failed to remove department.';
      return { success: false, message: msg };
    }
  },
};
