import { apiClient } from './apiClient';

export const subjectService = {
  async getAllSubjects(options = {}) {
    return apiClient.getCached('/api/subjects', {
      staleTimeMs: apiClient.CACHE_TTL.SUBJECTS,
      forceRefresh: options.forceRefresh,
      signal: options.signal,
    });
  },

  async createSubject(subject) {
    const res = await apiClient.post('/api/subjects', subject);
    apiClient.invalidateCache(['/api/subjects', '/api/faculty/subjects', '/api/admin/subjects']);
    return res;
  },

  async assignFacultyToSubject(subjectId, facultyId) {
    const res = await apiClient.post('/api/subjects/assign', { subjectId, facultyId });
    apiClient.invalidateCache(['/api/subjects', '/api/faculty/subjects', '/api/admin/subjects', '/api/admin/faculty']);
    return res;
  },
};
