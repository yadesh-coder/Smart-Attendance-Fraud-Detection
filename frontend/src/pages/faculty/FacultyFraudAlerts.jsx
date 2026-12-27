import React, { useState, useEffect } from 'react';
import { useNavigate } from 'react-router-dom';
import { PageHeader } from '../../components/layout/PageHeader';
import { Card } from '../../components/common/Card';
import { Button } from '../../components/common/Button';
import { EmptyState } from '../../components/common/EmptyState';
import { StatusBadge } from '../../components/common/StatusBadge';
import { FraudStatusBadge } from '../../components/common/FraudStatusBadge';
import { RiskBadge } from '../../components/common/RiskBadge';
import { SearchBar } from '../../components/tables/SearchBar';
import { facultyService } from '../../services/facultyService';
import { ShieldAlert, Eye, AlertCircle } from 'lucide-react';

export const FacultyFraudAlerts = () => {
  const navigate = useNavigate();
  const [alerts, setAlerts] = useState([]);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState(null);
  const [search, setSearch] = useState('');

  useEffect(() => {
    let isMounted = true;
    const fetchAlerts = async () => {
      setLoading(true);
      setError(null);
      try {
        const data = await facultyService.getFacultyFraudAlerts();
        if (isMounted) {
          setAlerts(data || []);
        }
      } catch (err) {
        if (isMounted) {
          setError('Failed to load fraud detection flags from backend server.');
        }
      } finally {
        if (isMounted) {
          setLoading(false);
        }
      }
    };

    fetchAlerts();
    return () => {
      isMounted = false;
    };
  }, []);

  const filteredAlerts = alerts.filter(
    (a) =>
      a.studentName?.toLowerCase().includes(search.toLowerCase()) ||
      a.studentRoll?.toLowerCase().includes(search.toLowerCase()) ||
      a.subjectName?.toLowerCase().includes(search.toLowerCase()) ||
      a.anomalyType?.toLowerCase().includes(search.toLowerCase())
  );

  return (
    <div className="space-y-6">
      <PageHeader
        title="Faculty Fraud Monitoring"
        subtitle="Review suspicious attendance flags and anomaly logs for your active class sessions."
      />

      {error && (
        <div className="p-4 rounded-xl bg-red-50 dark:bg-red-950/50 border border-red-200 dark:border-red-800 text-red-700 dark:text-red-300 text-xs flex items-center space-x-2">
          <AlertCircle className="w-4 h-4 shrink-0" />
          <span>{error}</span>
        </div>
      )}

      <Card padding={false}>
        <div className="p-4 border-b border-slate-200 dark:border-slate-800">
          <SearchBar
            value={search}
            onChange={setSearch}
            placeholder="Search alerts by student name, roll number, or subject..."
          />
        </div>

        {loading ? (
          <div className="py-12 text-center text-xs text-slate-400">Loading fraud alerts...</div>
        ) : filteredAlerts.length === 0 ? (
          <EmptyState
            title="No fraud alerts available"
            description="No suspicious or proxy attendance attempts detected in your classes."
            icon={<ShieldAlert className="w-8 h-8" />}
          />
        ) : (
          <div className="overflow-x-auto">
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
                {filteredAlerts.map((a) => (
                  <tr key={a.id} className="hover:bg-[#1A1D21] transition-colors">
                    <td className="py-3 px-3">
                      <div className="font-semibold text-[#F5F5F5]">{a.studentName}</div>
                      <div className="font-mono text-[11px] text-[#9CA3AF]">{a.studentRoll}</div>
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
                        onClick={() => navigate(`/faculty/fraud-alerts/${a.id}`)}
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
      </Card>
    </div>
  );
};
