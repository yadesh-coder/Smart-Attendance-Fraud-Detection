import { apiClient } from './apiClient';

export const adminService = {
  // Dashboard APIs
  async getDashboardMetrics() {
    try {
      const metrics = await apiClient.get('/api/admin/metrics');
      return metrics;
    } catch {
      // Graceful fallback for non-existent admin metrics endpoint
      const faculty = await this.getFacultyList();
      return {
        totalFaculty: faculty.length,
        totalStudents: 0,
        totalSubjects: 0,
        fraudAlertsCount: 0,
      };
    }
  },

  async getRecentActivities() {
    try {
      return await apiClient.get('/api/admin/activities');
    } catch {
      return [];
    }
  },

  // Faculty Management APIs (Connected to backend Faculty Service /api/admin/faculty)
  async getFacultyList() {
    try {
      const list = await apiClient.get('/api/admin/faculty');
      return (list || []).map(f => ({
        id: String(f.id),
        employeeId: f.employeeId || '',
        name: f.fullName || f.name || '',
        email: f.email || '',
        department: f.department || '',
        designation: f.designation || 'Professor',
        status: f.status || 'ACTIVE',
        assignedSubjectsCount: f.assignedSubjectsCount || 0,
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
        assignedSubjectsCount: f.assignedSubjectsCount || 0,
        phone: f.phone || '',
      };
    } catch {
      return null;
    }
  },

  async addFaculty(data) {
    const payload = {
      email: data.email,
      password: data.password || 'facultyPass123',
      fullName: data.fullName || data.name || 'Faculty Member',
      employeeId: data.employeeId || `EMP${Math.floor(Math.random() * 10000)}`,
      department: data.department || 'Computer Science',
      designation: data.designation || 'Professor',
      phone: data.phone || '1234567890',
    };
    const f = await apiClient.post('/api/admin/faculty', payload);
    return {
      id: String(f.id),
      employeeId: f.employeeId || '',
      name: f.fullName || f.name || '',
      email: f.email || '',
      department: f.department || '',
      designation: f.designation || 'Professor',
      status: f.status || 'ACTIVE',
      assignedSubjectsCount: 0,
      phone: f.phone || '',
    };
  },

  async updateFaculty(id, data) {
    const f = await apiClient.put(`/api/admin/faculty/${id}`, data);
    return {
      id: String(f.id),
      employeeId: f.employeeId || '',
      name: f.fullName || f.name || '',
      email: f.email || '',
      department: f.department || '',
      designation: f.designation || 'Professor',
      status: f.status || 'ACTIVE',
      assignedSubjectsCount: 0,
      phone: f.phone || '',
    };
  },

  async toggleFacultyStatus(id, newStatus) {
    try {
      await apiClient.put(`/api/admin/faculty/${id}`, { status: newStatus });
      return true;
    } catch {
      return false;
    }
  },

  async removeFaculty(id) {
    try {
      const res = await apiClient.delete(`/api/admin/faculty/${id}`);
      return { success: true, message: res?.message || 'Faculty member and associated faculty data removed successfully.' };
    } catch (err) {
      const msg = err?.response?.data?.message || err?.message || 'Failed to remove faculty member.';
      return { success: false, message: msg };
    }
  },

  // Student View APIs (Admin view)
  async getStudentList() {
    try {
      const list = await apiClient.get('/api/admin/students');
      return (list || []).map(s => ({
        id: String(s.id),
        rollNumber: s.rollNumber || s.studentId || s.student_id || String(s.id),
        name: s.fullName || s.name || s.full_name || '',
        email: s.email || '',
        department: s.department || '',
        semester: Number(s.semester || s.academicYear || 1),
        section: s.section || 'A',
        faceRegistered: !!s.faceRegistered || s.enrollmentStatus === 'COMPLETED',
        deviceRegistered: !!s.deviceRegistered || s.enrollmentStatus === 'COMPLETED',
        status: s.status || 'ACTIVE',
      }));
    } catch {
      return [];
    }
  },

  async getStudentById(id) {
    try {
      const s = await apiClient.get(`/api/admin/students/${id}`);
      if (!s) return null;
      return {
        id: String(s.id),
        rollNumber: s.rollNumber || s.studentId || s.student_id || String(s.id),
        name: s.fullName || s.name || s.full_name || '',
        email: s.email || '',
        department: s.department || '',
        semester: Number(s.semester || s.academicYear || 1),
        section: s.section || 'A',
        faceRegistered: !!s.faceRegistered || s.enrollmentStatus === 'COMPLETED',
        deviceRegistered: !!s.deviceRegistered || s.enrollmentStatus === 'COMPLETED',
        status: s.status || 'ACTIVE',
      };
    } catch {
      return null;
    }
  },

  // Subject View APIs (Admin view)
  async getSubjectList() {
    try {
      return await apiClient.get('/api/admin/subjects');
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
  async getFraudAlerts() {
    try {
      return await apiClient.get('/api/admin/fraud');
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
  async getSystemSettings() {
    try {
      return await apiClient.get('/api/admin/settings');
    } catch {
      return {
        geoFencingRadiusMeters: 50,
        faceRecognitionThreshold: 85,
        qrCodeValiditySeconds: 30,
        requireDeviceVerification: true,
        allowProxyAppeal: true,
        notifyOnCriticalFraud: true,
      };
    }
  },

  async updateSystemSettings(settings) {
    try {
      await apiClient.put('/api/admin/settings', settings);
      return true;
    } catch {
      return false;
    }
  },

  // Profile APIs
  async getAdminProfile() {
    try {
      return await apiClient.get('/api/admin/profile');
    } catch {
      return null;
    }
  },

  async updateAdminProfile(data) {
    try {
      await apiClient.put('/api/admin/profile', data);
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
  async getDepartments() {
    try {
      const res = await apiClient.get('/api/admin/departments');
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
    return {
      id: String(res.id),
      name: res.name || '',
      code: res.code || '',
    };
  },

  async deleteDepartment(id) {
    try {
      const res = await apiClient.delete(`/api/admin/departments/${id}`);
      return { success: true, message: res?.message || 'Department removed successfully.' };
    } catch (err) {
      const msg = err?.response?.data?.message || err?.message || 'Failed to remove department.';
      return { success: false, message: msg };
    }
  },
};
