import { apiClient } from './apiClient';

export const fraudService = {
  async getFraudAlerts() {
    return apiClient.get('/api/fraud/alerts');
  },

  async getFraudDetails(id) {
    return apiClient.get(`/api/fraud/alerts/${id}`);
  },

  async updateAlertStatus(alertId, status) {
    return apiClient.patch(`/api/fraud/alerts/${alertId}`, { status });
  },
};
