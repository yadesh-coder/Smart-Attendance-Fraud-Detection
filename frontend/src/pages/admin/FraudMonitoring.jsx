import React, { useState, useEffect } from 'react';
import { useNavigate } from 'react-router-dom';
import { PageHeader } from '../../components/layout/PageHeader';
import { Button } from '../../components/common/Button';
import { EmptyState } from '../../components/common/EmptyState';
import { LoadingSpinner } from '../../components/common/LoadingSpinner';
import { ErrorState } from '../../components/common/ErrorState';
import { SearchBar } from '../../components/tables/SearchBar';
import { Filter } from '../../components/tables/Filter';
import { StatusBadge } from '../../components/common/StatusBadge';
import { FraudStatusBadge } from '../../components/common/FraudStatusBadge';
import { RiskBadge } from '../../components/common/RiskBadge';
import { Eye, ShieldAlert } from 'lucide-react';
import { adminService } from '../../services/adminService';

export const FraudMonitoring = () => {
  const navigate = useNavigate();
  const [search, setSearch] = useState('');
  const [riskFilter, setRiskFilter] = useState('');
  const [fraudFilter, setFraudFilter] = useState('');
  const [subjectFilter, setSubjectFilter] = useState('');
  const [dateFilter, setDateFilter] = useState('');
  const [deptFilter, setDeptFilter] = useState('');

  const [loading, setLoading] = useState(true);
  const [error, setError] = useState(false);
  const [alerts, setAlerts] = useState([]);

  const fetchFraudAlerts = async () => {
    setLoading(true);
    setError(false);
    try {
      const data = await adminService.getFraudAlerts();
      setAlerts(data || []);
    } catch {
      setError(true);
    } finally {
      setLoading(false);
    }
  };

  useEffect(() => {
    fetchFraudAlerts();
  }, []);

  const filteredData = alerts.filter((item) => {
    const matchesSearch =
      !search ||
      item.studentName?.toLowerCase().includes(search.toLowerCase()) ||
      item.studentRoll?.toLowerCase().includes(search.toLowerCase()) ||
      item.subjectName?.toLowerCase().includes(search.toLowerCase()) ||
      item.subjectCode?.toLowerCase().includes(search.toLowerCase());

    const matchesRisk = !riskFilter || item.riskLevel === riskFilter || item.severity === riskFilter;
    const matchesFraud = !fraudFilter || item.fraudStatus === fraudFilter;
    const matchesSubject = !subjectFilter || item.subjectCode === subjectFilter || item.subjectName === subjectFilter;
    const matchesDate = !dateFilter || item.sessionDate === dateFilter || item.timestamp?.includes(dateFilter);
    const matchesDept = !deptFilter || item.department === deptFilter;

    return matchesSearch && matchesRisk && matchesFraud && matchesSubject && matchesDate && matchesDept;
  });

  return (
    <div className="space-y-6">
      <PageHeader
        title="Admin Fraud & Anomaly Monitoring"
        subtitle="System-wide audit trail monitoring suspicious attendance attempts, proxy alerts, and security risk levels."
      />

      {/* Search and Filters */}
      <div className="space-y-3">
        <SearchBar
          value={search}
          onChange={setSearch}
          placeholder="Search by student name, student ID, or subject..."
        />

        <div className="flex flex-wrap items-center gap-2">
          <Filter
            value={riskFilter}
            onChange={setRiskFilter}
            label="All Risk Levels"
            options={[
              { label: 'Critical', value: 'CRITICAL' },
              { label: 'High', value: 'HIGH' },
              { label: 'Medium', value: 'MEDIUM' },
              { label: 'Low', value: 'LOW' },
            ]}
          />
          <Filter
            value={fraudFilter}
            onChange={setFraudFilter}
            label="All Fraud Statuses"
            options={[
              { label: 'Safe', value: 'SAFE' },
              { label: 'Suspicious', value: 'SUSPICIOUS' },
              { label: 'Rejected', value: 'REJECTED' },
              { label: 'Pending', value: 'PENDING' },
            ]}
          />
          <Filter
            value={deptFilter}
            onChange={setDeptFilter}
            label="All Depts"
            options={Array.from(new Set(alerts.map((a) => a.department).filter(Boolean))).map((d) => ({ label: d, value: d }))}
          />
          <input
            type="date"
            value={dateFilter}
            onChange={(e) => setDateFilter(e.target.value)}
            className="text-xs rounded-lg border border-slate-300 dark:border-slate-700 bg-white dark:bg-slate-900 px-3 py-2 text-slate-800 dark:text-slate-200 focus:outline-none focus:ring-2 focus:ring-[#D4FF00]/20 focus:border-[#D4FF00]/70"
          />
        </div>
      </div>

      {loading ? (
        <div className="py-12 bg-white dark:bg-slate-900 border border-slate-200 dark:border-slate-800 rounded-xl flex justify-center">
          <LoadingSpinner label="Loading Fraud Alerts..." size="md" />
        </div>
      ) : error ? (
        <ErrorState
          title="Unable to load data"
          message="Failed to connect to fraud monitoring service."
          onRetry={fetchFraudAlerts}
        />
      ) : filteredData.length === 0 ? (
        <EmptyState
          title="No suspicious attendance activity available"
          description="No fraud alerts or suspicious attendance logs exist across the system."
          icon={<ShieldAlert className="w-8 h-8" />}
        />
      ) : (
        <div className="bg-white dark:bg-slate-900 border border-slate-200 dark:border-slate-800 rounded-xl overflow-x-auto">
          <table className="w-full text-left border-collapse table-auto">
            <thead>
              <tr className="border-b border-[#272A2E] bg-[#111315] text-[11px] font-semibold text-[#9CA3AF] uppercase tracking-wider">
                <th className="py-3 px-3">Student</th>
                <th className="py-3 px-3">Subject / Session</th>
                <th className="py-3 px-3">Date & Time</th>
                <th className="py-3 px-3">Attendance</th>
                <th className="py-3 px-3">Fraud</th>
                <th className="py-3 px-3">Risk</th>
                <th className="py-3 px-3 text-right">Action</th>
              </tr>
            </thead>
            <tbody className="divide-y divide-[#232629] text-xs">
              {filteredData.map((a) => (
                <tr key={a.id} className="hover:bg-[#1A1D21] transition-colors">
                  <td className="py-3 px-3">
                    <div className="font-semibold text-[#F5F5F5]">{a.studentName}</div>
                    <div className="font-mono text-[11px] text-[#9CA3AF]">{a.studentRoll} • {a.facultyName || 'Faculty'}</div>
                  </td>
                  <td className="py-3 px-3">
                    <div className="font-medium text-[#E4E4E7]">{a.subjectName || a.subjectCode || 'N/A'}</div>
                    <div className="font-mono text-[11px] text-[#9CA3AF]">{a.sessionId}</div>
                  </td>
                  <td className="py-3 px-3 text-[#A1A1AA] whitespace-nowrap">
                    <div className="tabular-nums">{a.sessionDate || a.timestamp?.split('T')[0] || 'N/A'}</div>
                    <div className="font-mono text-[11px] text-[#9CA3AF] tabular-nums">{a.sessionTime || a.timestamp?.split('T')[1]?.substring(0, 5) || 'N/A'}</div>
                  </td>
                  <td className="py-3 px-3">
                    <StatusBadge status={a.attendanceStatus || (a.fraudStatus === 'SAFE' ? 'PRESENT' : a.fraudStatus === 'REJECTED' ? 'REJECTED' : 'SUSPICIOUS')} />
                  </td>
                  <td className="py-3 px-3">
                    <FraudStatusBadge status={a.decision || a.fraudStatus || 'PENDING'} />
                  </td>
                  <td className="py-3 px-3">
                    <RiskBadge riskLevel={a.riskLevel} />
                  </td>
                  <td className="py-3 px-3 text-right whitespace-nowrap">
                    <Button
                      variant="outline"
                      size="sm"
                      icon={<Eye className="w-3.5 h-3.5 text-[#D4FF00]" />}
                      onClick={() => navigate(`/admin/fraud/${a.id}`)}
                    >
                      View
                    </Button>
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      )}
    </div>
  );
};
