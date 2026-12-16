import { apiClient } from './apiClient';

export const subjectService = {
  async getAllSubjects() {
    return apiClient.get('/api/subjects');
  },

  async createSubject(subject) {
    return apiClient.post('/api/subjects', subject);
  },

  async assignFacultyToSubject(subjectId, facultyId) {
    return apiClient.post('/api/subjects/assign', { subjectId, facultyId });
  },
};
