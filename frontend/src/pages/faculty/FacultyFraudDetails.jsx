import React, { useState, useEffect } from 'react';
import { useParams, useNavigate } from 'react-router-dom';
import { PageHeader } from '../../components/layout/PageHeader';
import { Card } from '../../components/common/Card';
import { StatusBadge } from '../../components/common/StatusBadge';
import { FraudStatusBadge } from '../../components/common/FraudStatusBadge';
import { RiskBadge } from '../../components/common/RiskBadge';
import { VerificationSummaryComponent } from '../../components/common/VerificationSummary';
import { facultyService } from '../../services/facultyService';
import { ArrowLeft, User, BookOpen, Calendar, Clock, AlertCircle, Cpu, ShieldAlert } from 'lucide-react';

export const FacultyFraudDetails = () => {
  const { id } = useParams();
  const navigate = useNavigate();

  const [alert, setAlert] = useState(null);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState(null);

  useEffect(() => {
    let isMounted = true;
    const fetchAlertDetails = async () => {
      if (!id) return;
      setLoading(true);
      setError(null);
      try {
        const data = await facultyService.getFraudAlertById(id);
        if (isMounted) {
          setAlert(data);
        }
      } catch (err) {
        if (isMounted) {
          setError('Failed to fetch fraud investigation record from backend.');
        }
      } finally {
        if (isMounted) {
          setLoading(false);
        }
      }
    };

    fetchAlertDetails();
    return () => {
      isMounted = false;
    };
  }, [id]);

  if (loading) {
    return <div className="p-8 text-center text-xs text-slate-400">Loading fraud investigation details...</div>;
  }

  return (
    <div className="space-y-6 max-w-3xl mx-auto">
      <div className="flex items-center space-x-3">
        <button
          onClick={() => navigate('/faculty/fraud-alerts')}
          className="p-2 text-slate-500 hover:text-slate-800 dark:hover:text-slate-200 rounded-lg border border-slate-200 dark:border-slate-800"
        >
          <ArrowLeft className="w-4 h-4" />
        </button>
        <PageHeader
          title={alert ? `Fraud Details: ${alert.studentName}` : 'Faculty Fraud Details'}
          subtitle={alert ? `Student ID: ${alert.studentRoll} | Session: ${alert.sessionId}` : 'Anomaly evaluation breakdown'}
        />
      </div>

      {error && (
        <div className="p-4 rounded-xl bg-red-50 dark:bg-red-950/50 border border-red-200 dark:border-red-800 text-red-700 dark:text-red-300 text-xs flex items-center space-x-2">
          <AlertCircle className="w-4 h-4 shrink-0" />
          <span>{error}</span>
        </div>
      )}

      {!alert ? (
        <Card>
          <div className="p-8 text-center text-slate-500 text-xs">
            Fraud record with ID "{id}" was not returned by the backend server.
          </div>
        </Card>
      ) : (
        <div className="space-y-6">
          {/* Event Context */}
          <Card title="Attendance Attempt Context">
            <div className="grid grid-cols-1 sm:grid-cols-2 gap-3 text-xs">
              <div className="flex items-start space-x-3 p-3 rounded-lg bg-slate-50 dark:bg-slate-800/50 border border-slate-200 dark:border-slate-800">
                <User className="w-4 h-4 text-[#D4FF00] mt-0.5" />
                <div>
                  <p className="font-semibold text-slate-500 dark:text-slate-400">Student & ID</p>
                  <p className="text-sm font-bold text-slate-900 dark:text-slate-100">{alert.studentName}</p>
                  <p className="font-mono text-[11px] text-slate-500">{alert.studentRoll}</p>
                </div>
              </div>

              <div className="flex items-start space-x-3 p-3 rounded-lg bg-slate-50 dark:bg-slate-800/50 border border-slate-200 dark:border-slate-800 min-w-0">
                <BookOpen className="w-4 h-4 text-emerald-600 mt-0.5 shrink-0" />
                <div className="min-w-0">
                  <p className="font-semibold text-slate-500 dark:text-slate-400">Subject & Session / Attempt</p>
                  <p className="text-sm font-bold text-slate-900 dark:text-slate-100 truncate">{alert.subjectName || alert.subjectCode || 'N/A'}</p>
                  <p className="font-mono text-[11px] text-slate-500 break-all">Session: {alert.sessionId}</p>
                  <p className="font-mono text-[11px] text-slate-500 break-all">Attempt: {alert.attemptId || 'N/A'}</p>
                </div>
              </div>

              <div className="flex items-start space-x-3 p-3 rounded-lg bg-slate-50 dark:bg-slate-800/50 border border-slate-200 dark:border-slate-800 min-w-0">
                <Calendar className="w-4 h-4 text-[#D4FF00] mt-0.5 shrink-0" />
                <div className="min-w-0">
                  <p className="font-semibold text-slate-500 dark:text-slate-400">Assessment & Date</p>
                  <p className="font-mono text-xs font-bold text-slate-800 dark:text-slate-200">{alert.sessionDate || alert.timestamp?.split('T')[0] || 'N/A'}</p>
                  <p className="font-mono text-[11px] text-slate-500 break-all">{alert.assessmentId || 'N/A'}</p>
                </div>
              </div>

              <div className="flex items-start space-x-3 p-3 rounded-lg bg-slate-50 dark:bg-slate-800/50 border border-slate-200 dark:border-slate-800 min-w-0">
                <Clock className="w-4 h-4 text-amber-600 mt-0.5 shrink-0" />
                <div className="min-w-0">
                  <p className="font-semibold text-slate-500 dark:text-slate-400">Time & Timestamp</p>
                  <p className="font-mono text-xs font-bold text-slate-800 dark:text-slate-200">
                    {alert.sessionTime || alert.timestamp?.split('T')[1]?.substring(0, 5) || 'N/A'}
                  </p>
                  <p className="font-mono text-[11px] text-slate-500 break-all">{alert.timestamp || 'N/A'}</p>
                </div>
              </div>
            </div>
          </Card>

          {/* Final Result Card */}
          <Card title="Final Backend Result">
            <div className="grid grid-cols-1 sm:grid-cols-3 gap-3 text-xs">
              <div className="p-3 rounded-lg bg-slate-50 dark:bg-slate-800/50 border border-slate-200 dark:border-slate-800 space-y-1">
                <p className="font-semibold text-slate-500">Attendance Status</p>
                <StatusBadge status={alert.attendanceStatus || (alert.fraudStatus === 'SAFE' ? 'PRESENT' : alert.fraudStatus === 'REJECTED' ? 'REJECTED' : 'SUSPICIOUS')} />
              </div>

              <div className="p-3 rounded-lg bg-slate-50 dark:bg-slate-800/50 border border-slate-200 dark:border-slate-800 space-y-1">
                <p className="font-semibold text-slate-500">Fraud Decision</p>
                <FraudStatusBadge status={alert.decision || alert.fraudStatus || 'PENDING'} />
              </div>

              <div className="p-3 rounded-lg bg-slate-50 dark:bg-slate-800/50 border border-slate-200 dark:border-slate-800 space-y-1">
                <p className="font-semibold text-slate-500">Risk Level</p>
                <RiskBadge riskLevel={alert.riskLevel} />
              </div>
            </div>

            <div className="mt-3 pt-3 border-t border-slate-200 dark:border-slate-800 text-xs flex flex-wrap items-center justify-between gap-2">
              <span className="flex items-center gap-1.5 text-slate-500 font-medium">
                <Cpu className="w-3.5 h-3.5 text-[#D4FF00]" /> ML IsolationForest
              </span>
              {typeof alert.mlAnomalyScore === 'number' || alert.mlAnomalyLabel ? (
                <div className="flex items-center gap-2 font-mono font-bold text-slate-800 dark:text-slate-200">
                  <span>{typeof alert.mlAnomalyScore === 'number' ? alert.mlAnomalyScore.toFixed(4) : 'Score N/A'}</span>
                  {alert.mlAnomalyLabel && (
                    <StatusBadge status={alert.mlAnomalyLabel === 'ANOMALOUS' ? 'HIGH' : 'LOW'} label={alert.mlAnomalyLabel} />
                  )}
                </div>
              ) : (
                <span className="text-[11px] text-slate-500 italic">
                  ML anomaly score unavailable or not yet computed.
                </span>
              )}
            </div>
          </Card>

          {/* Triggered Fraud Rules */}
          <Card title="Triggered Fraud Rules" subtitle="Deterministic & ML security rules evaluated by backend">
            {Array.isArray(alert.triggeredRules) && alert.triggeredRules.length > 0 ? (
              <div className="space-y-2.5 text-xs">
                {alert.triggeredRules.map((rule, i) => (
                  <div key={`${rule.ruleCode || 'RULE'}-${i}`} className="p-3 rounded-lg border border-slate-200 dark:border-slate-800 bg-slate-50 dark:bg-slate-800/40 flex items-start justify-between gap-3">
                    <div className="space-y-0.5 min-w-0">
                      <div className="flex items-center gap-2">
                        <ShieldAlert className="w-3.5 h-3.5 text-amber-600 shrink-0" />
                        <span className="font-mono font-bold text-slate-900 dark:text-slate-100 break-all">{rule.ruleCode}</span>
                      </div>
                      <p className="text-slate-600 dark:text-slate-400">{rule.ruleDescription}</p>
                    </div>
                    <RiskBadge riskLevel={rule.severity} />
                  </div>
                ))}
              </div>
            ) : (
              <p className="text-xs text-slate-500 italic">No triggered fraud rules reported by backend.</p>
            )}
          </Card>

          {/* Verification Summary */}
          <Card title="Verification Summary" subtitle="Authoritative signal statuses from backend verification">
            <VerificationSummaryComponent summary={alert.verificationSummary} />
          </Card>
        </div>
      )}
    </div>
  );
};
