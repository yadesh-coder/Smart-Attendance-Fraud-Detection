import React, { useState, useEffect } from 'react';
import { useNavigate } from 'react-router-dom';
import { Card } from '../../components/common/Card';
import { EmptyState } from '../../components/common/EmptyState';
import { LoadingSpinner } from '../../components/common/LoadingSpinner';
import { ErrorState } from '../../components/common/ErrorState';
import { FraudStatusBadge } from '../../components/common/FraudStatusBadge';
import { RiskBadge } from '../../components/common/RiskBadge';
import { ChevronRight, Settings, Users, GraduationCap, ShieldAlert, Building2 } from 'lucide-react';
import { adminService } from '../../services/adminService';

export const AdminDashboard = () => {
  const navigate = useNavigate();
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState(false);
  const [metrics, setMetrics] = useState(null);
  const [activities, setActivities] = useState([]);
  const [fraudAlerts, setFraudAlerts] = useState([]);

  const fetchDashboardData = async () => {
    setError(false);
    try {
      const [mRes, aRes, fRes] = await Promise.allSettled([
        adminService.getDashboardMetrics(),
        adminService.getRecentActivities(),
        adminService.getFraudAlerts(),
      ]);
      if (mRes.status === 'fulfilled') setMetrics(mRes.value);
      if (aRes.status === 'fulfilled') setActivities(aRes.value || []);
      if (fRes.status === 'fulfilled') setFraudAlerts(fRes.value || []);
      if (mRes.status === 'rejected' && aRes.status === 'rejected' && fRes.status === 'rejected') {
        setError(true);
      }
    } catch {
      setError(true);
    } finally {
      setLoading(false);
    }
  };

  useEffect(() => {
    fetchDashboardData();
  }, []);

  if (loading) {
    return (
      <div className="py-16">
        <LoadingSpinner label="Loading Admin Dashboard..." size="lg" />
      </div>
    );
  }

  if (error) {
    return (
      <ErrorState
        title="Unable to load dashboard metrics"
        message="Could not connect to administrative service endpoints."
        onRetry={fetchDashboardData}
      />
    );
  }

  const fmtCount = (v) => (v !== null && v !== undefined ? v : '—');

  const shortcuts = [
    { label: 'Faculty', path: '/admin/faculty', icon: Users },
    { label: 'Students', path: '/admin/students', icon: GraduationCap },
    { label: 'Departments', path: '/admin/departments', icon: Building2 },
    { label: 'Fraud Logs', path: '/admin/fraud', icon: ShieldAlert },
    { label: 'Settings', path: '/admin/settings', icon: Settings },
  ];

  return (
    <div className="space-y-6">
      <div>
        <p className="text-[11px] font-semibold uppercase tracking-[0.16em] text-[#D4FF00]">
          Admin Overview
        </p>
        <h1 className="font-display text-2xl sm:text-[30px] font-bold tracking-tight text-[#F5F5F5] mt-0.5">
          Admin Control Center
        </h1>
        <p className="text-[13px] text-[#858B92] mt-1">
          Institutional overview, fraud monitoring, and system configuration.
        </p>
      </div>

      {/* Unified KPI Strip */}
      <div className="grid grid-cols-2 lg:grid-cols-4 bg-[#17191B] border border-[#303236] rounded-2xl divide-y lg:divide-y-0 lg:divide-x divide-[#25282B] overflow-hidden">
        <div className="p-5 sm:p-6">
          <p className="text-[11px] font-medium uppercase tracking-[0.12em] text-[#858B92]">
            Total Faculty
          </p>
          <p className="font-display text-3xl sm:text-[36px] font-bold text-[#F5F5F5] tabular-nums mt-1.5 leading-none">
            {fmtCount(metrics?.totalFaculty)}
          </p>
        </div>
        <div className="p-5 sm:p-6">
          <p className="text-[11px] font-medium uppercase tracking-[0.12em] text-[#858B92]">
            Total Students
          </p>
          <p className="font-display text-3xl sm:text-[36px] font-bold text-[#F5F5F5] tabular-nums mt-1.5 leading-none">
            {fmtCount(metrics?.totalStudents)}
          </p>
        </div>
        <div className="p-5 sm:p-6">
          <p className="text-[11px] font-medium uppercase tracking-[0.12em] text-[#858B92]">
            Total Subjects
          </p>
          <p className="font-display text-3xl sm:text-[36px] font-bold text-[#F5F5F5] tabular-nums mt-1.5 leading-none">
            {fmtCount(metrics?.totalSubjects)}
          </p>
        </div>
        <div className="p-5 sm:p-6">
          <p className="text-[11px] font-medium uppercase tracking-[0.12em] text-[#858B92]">
            Fraud Alerts
          </p>
          <p
            className={`font-display text-3xl sm:text-[36px] font-bold tabular-nums mt-1.5 leading-none ${
              (metrics?.fraudAlertsCount || 0) > 0 ? 'text-[#F87171]' : 'text-[#D4FF00]'
            }`}
          >
            {fmtCount(metrics?.fraudAlertsCount)}
          </p>
        </div>
      </div>

      {/* Asymmetric Main Grid (items-start prevents stretched empty cards) */}
      <div className="grid grid-cols-1 lg:grid-cols-12 gap-5 items-start">
        {/* Management Shortcuts */}
        <div className="lg:col-span-4 space-y-5">
          <Card title="Quick Management">
            <div className="divide-y divide-[#232629]">
              {shortcuts.map((s) => {
                const Icon = s.icon;
                return (
                  <button
                    key={s.path}
                    type="button"
                    onClick={() => navigate(s.path)}
                    className="w-full py-2.5 flex items-center justify-between text-[13px] font-medium text-[#E4E4E7] hover:text-[#D4FF00] transition-colors cursor-pointer"
                  >
                    <span className="inline-flex items-center gap-2.5">
                      <Icon className="w-4 h-4 text-[#9CA3AF]" />
                      {s.label}
                    </span>
                    <ChevronRight className="w-4 h-4 text-[#9CA3AF]" />
                  </button>
                );
              })}
            </div>
          </Card>

          <Card title="Platform Health">
            <div className="space-y-2 text-xs text-[#9CA3AF] leading-relaxed">
              <p>
                Live health probes for API Gateway, Eureka, and ML services are not
                connected to this dashboard endpoint.
              </p>
              <p className="text-[11px] text-[#A1A1AA]">
                Service availability is intentionally not displayed as online here to
                avoid unverified status indicators.
              </p>
            </div>
          </Card>
        </div>

        {/* Fraud Monitoring Summary */}
        <Card
          className="lg:col-span-8"
          title="Fraud Monitoring Summary"
          subtitle="Flagged attendance attempts across all departments"
          action={
            <button
              type="button"
              onClick={() => navigate('/admin/fraud')}
              className="inline-flex items-center gap-1 text-xs font-semibold text-[#D4FF00] hover:underline cursor-pointer"
            >
              <span>View All</span>
              <ChevronRight className="w-3.5 h-3.5" />
            </button>
          }
        >
          {fraudAlerts.length === 0 ? (
            <EmptyState
              title="No fraud alerts available"
              description="No suspicious attendance activities or biometric anomalies have been flagged."
            />
          ) : (
            <div className="divide-y divide-[#25282B]">
              {fraudAlerts.slice(0, 6).map((alert) => {
                const fraudDecision = alert.fraudStatus || alert.decision || 'PENDING';
                const riskLevel = alert.riskLevel || null;
                const contextText = [
                  alert.subjectCode || alert.subjectName || null,
                  alert.mlAnomalyLabel === 'ANOMALOUS' ? 'ML Anomaly' : null,
                ].filter(Boolean).join(' · ') || 'Details unavailable';
                return (
                  <div
                    key={alert.id || alert.assessmentId || alert.attemptId}
                    className="flex items-center justify-between gap-3 py-3 text-xs"
                  >
                    <div className="min-w-0">
                      <p className="text-[13px] font-semibold text-[#F5F5F5] truncate">
                        {alert.studentName || 'Unknown Student'}
                      </p>
                      <p className="text-[#9CA3AF] text-[11px] truncate mt-0.5">
                        {contextText}
                      </p>
                    </div>
                    <div className="flex items-center gap-1.5 shrink-0">
                      <FraudStatusBadge status={fraudDecision} />
                      <RiskBadge riskLevel={riskLevel} />
                    </div>
                  </div>
                );
              })}
            </div>
          )}
        </Card>
      </div>

      {/* Recent Administrative Activity */}
      <Card
        title="Recent Administrative Activity"
        subtitle="Audit log of provisions, updates, and configuration changes"
      >
        {activities.length === 0 ? (
          <EmptyState
            title="No recent activity recorded"
            description="Administrative actions will appear here as accounts are provisioned and settings updated."
          />
        ) : (
          <div className="divide-y divide-[#25282B]">
            {activities.map((act) => (
              <div
                key={act.id}
                className="flex flex-col sm:flex-row sm:items-center justify-between gap-1 py-3 text-xs"
              >
                <div className="min-w-0">
                  <p className="font-semibold text-[#F5F5F5]">{act.action}</p>
                  <p className="text-[#858B92] text-[11px] truncate">{act.target}</p>
                </div>
                <span className="font-mono text-[11px] text-[#858B92] tabular-nums shrink-0">
                  {act.timestamp}
                </span>
              </div>
            ))}
          </div>
        )}
      </Card>
    </div>
  );
};
