import React, { useState, useEffect } from 'react';
import { useParams, useNavigate } from 'react-router-dom';
import { PageHeader } from '../../components/layout/PageHeader';
import { Card } from '../../components/common/Card';
import { Button } from '../../components/common/Button';
import { StatusBadge } from '../../components/common/StatusBadge';
import { FraudStatusBadge } from '../../components/common/FraudStatusBadge';
import { RiskBadge } from '../../components/common/RiskBadge';
import { VerificationSummaryComponent } from '../../components/common/VerificationSummary';
import { LoadingSpinner } from '../../components/common/LoadingSpinner';
import { ErrorState } from '../../components/common/ErrorState';
import { EmptyState } from '../../components/common/EmptyState';
import { adminService } from '../../services/adminService';
import { ArrowLeft, User, BookOpen, Calendar, Clock, Cpu, ShieldAlert } from 'lucide-react';

export const FraudDetails = () => {
  const { id } = useParams();
  const navigate = useNavigate();

  const [loading, setLoading] = useState(true);
  const [error, setError] = useState(false);
  const [alertDetails, setAlertDetails] = useState(null);

  const fetchAlertDetails = async () => {
    if (!id) return;
    setLoading(true);
    setError(false);
    try {
      const data = await adminService.getFraudAlertById(id);
      setAlertDetails(data);
    } catch {
      setError(true);
    } finally {
      setLoading(false);
    }
  };

  useEffect(() => {
    fetchAlertDetails();
  }, [id]);

  if (loading) {
    return (
      <div className="py-12">
        <LoadingSpinner label="Loading Fraud Alert Details..." size="lg" />
      </div>
    );
  }

  if (error) {
    return (
      <ErrorState
        title="Unable to load fraud alert details"
        message="Failed to retrieve security alert payload from server."
        onRetry={fetchAlertDetails}
      />
    );
  }

  if (!alertDetails) {
    return (
      <EmptyState
        title="Fraud alert record not found"
        description="No alert matching the specified alert ID exists in the security database."
        actionLabel="Back to Fraud Monitoring"
        onAction={() => navigate('/admin/fraud')}
      />
    );
  }

  return (
    <div className="space-y-6 max-w-3xl mx-auto">
      <PageHeader
        title="Admin Fraud Record Details"
        subtitle={`Assessment: ${alertDetails.assessmentId || alertDetails.id} | Attempt: ${alertDetails.attemptId || 'N/A'}`}
        action={
          <Button
            variant="outline"
            size="sm"
            icon={<ArrowLeft className="w-4 h-4" />}
            onClick={() => navigate('/admin/fraud')}
          >
            Back to Fraud Monitoring
          </Button>
        }
      />

      {/* Student & Session Context Card */}
      <Card title="Attendance Event Context" subtitle="Non-sensitive session and identity details">
        <div className="grid grid-cols-1 sm:grid-cols-2 gap-3 text-xs">
          <div className="flex items-start space-x-3 p-3 rounded-lg bg-slate-50 dark:bg-slate-800/50 border border-slate-200 dark:border-slate-800 min-w-0">
            <User className="w-4 h-4 text-[#D4FF00] mt-0.5 shrink-0" />
            <div className="min-w-0">
              <p className="font-semibold text-slate-500 dark:text-slate-400">Student & Student ID</p>
              <p className="text-sm font-bold text-slate-900 dark:text-slate-100 truncate">{alertDetails.studentName || 'Student'}</p>
              <p className="font-mono text-[11px] text-slate-500 truncate">{alertDetails.studentRoll || 'N/A'}</p>
            </div>
          </div>

          <div className="flex items-start space-x-3 p-3 rounded-lg bg-slate-50 dark:bg-slate-800/50 border border-slate-200 dark:border-slate-800 min-w-0">
            <BookOpen className="w-4 h-4 text-[#D4FF00] mt-0.5 shrink-0" />
            <div className="min-w-0">
              <p className="font-semibold text-slate-500 dark:text-slate-400">Subject & Faculty</p>
              <p className="text-sm font-bold text-slate-900 dark:text-slate-100 truncate">{alertDetails.subjectName || alertDetails.subjectCode || 'Subject'}</p>
              <p className="text-[11px] text-slate-500 truncate">{alertDetails.facultyName || 'Faculty Member'}</p>
            </div>
          </div>

          <div className="flex items-start space-x-3 p-3 rounded-lg bg-slate-50 dark:bg-slate-800/50 border border-slate-200 dark:border-slate-800 min-w-0">
            <Calendar className="w-4 h-4 text-[#D4FF00] mt-0.5 shrink-0" />
            <div className="min-w-0">
              <p className="font-semibold text-slate-500 dark:text-slate-400">Session ID & Attempt ID</p>
              <p className="font-mono text-xs font-bold text-slate-800 dark:text-slate-200 break-all">{alertDetails.sessionId}</p>
              <p className="font-mono text-[11px] text-slate-500 break-all">{alertDetails.attemptId || 'N/A'}</p>
            </div>
          </div>

          <div className="flex items-start space-x-3 p-3 rounded-lg bg-slate-50 dark:bg-slate-800/50 border border-slate-200 dark:border-slate-800 min-w-0">
            <Clock className="w-4 h-4 text-amber-600 mt-0.5 shrink-0" />
            <div className="min-w-0">
              <p className="font-semibold text-slate-500 dark:text-slate-400">Date & Timestamp</p>
              <p className="font-mono text-xs font-bold text-slate-800 dark:text-slate-200">
                {alertDetails.sessionDate || alertDetails.timestamp?.split('T')[0] || 'N/A'} {alertDetails.sessionTime || alertDetails.timestamp?.split('T')[1]?.substring(0, 5) || ''}
              </p>
              <p className="font-mono text-[11px] text-slate-500 break-all">{alertDetails.timestamp || 'N/A'}</p>
            </div>
          </div>
        </div>
      </Card>

      {/* Outcome Banner */}
      <Card title="Final Backend Assessment">
        <div className="grid grid-cols-1 sm:grid-cols-3 gap-3 text-xs">
          <div className="p-3 rounded-lg bg-slate-50 dark:bg-slate-800/50 border border-slate-200 dark:border-slate-800 space-y-1">
            <p className="font-semibold text-slate-500">Attendance Status</p>
            <StatusBadge status={alertDetails.attendanceStatus || (alertDetails.fraudStatus === 'SAFE' ? 'PRESENT' : alertDetails.fraudStatus === 'REJECTED' ? 'REJECTED' : 'SUSPICIOUS')} />
          </div>

          <div className="p-3 rounded-lg bg-slate-50 dark:bg-slate-800/50 border border-slate-200 dark:border-slate-800 space-y-1">
            <p className="font-semibold text-slate-500">Fraud Decision</p>
            <FraudStatusBadge status={alertDetails.decision || alertDetails.fraudStatus || 'PENDING'} />
          </div>

          <div className="p-3 rounded-lg bg-slate-50 dark:bg-slate-800/50 border border-slate-200 dark:border-slate-800 space-y-1">
            <p className="font-semibold text-slate-500">Risk Level</p>
            <RiskBadge riskLevel={alertDetails.riskLevel} />
          </div>
        </div>

        <div className="mt-3 pt-3 border-t border-slate-200 dark:border-slate-800 text-xs flex flex-wrap items-center justify-between gap-2">
          <span className="flex items-center gap-1.5 text-slate-500 font-medium">
            <Cpu className="w-3.5 h-3.5 text-[#D4FF00]" /> ML IsolationForest
          </span>
          {typeof alertDetails.mlAnomalyScore === 'number' || alertDetails.mlAnomalyLabel ? (
            <div className="flex items-center gap-2 font-mono font-bold text-slate-800 dark:text-slate-200">
              <span>{typeof alertDetails.mlAnomalyScore === 'number' ? alertDetails.mlAnomalyScore.toFixed(4) : 'Score N/A'}</span>
              {alertDetails.mlAnomalyLabel && (
                <StatusBadge status={alertDetails.mlAnomalyLabel === 'ANOMALOUS' ? 'HIGH' : 'LOW'} label={alertDetails.mlAnomalyLabel} />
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
        {Array.isArray(alertDetails.triggeredRules) && alertDetails.triggeredRules.length > 0 ? (
          <div className="space-y-2.5 text-xs">
            {alertDetails.triggeredRules.map((rule, i) => (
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

      {/* Verification Summary Component */}
      <Card title="Verification Summary" subtitle="Authoritative signal statuses from backend verification">
        <VerificationSummaryComponent summary={alertDetails.verificationSummary} />
      </Card>
    </div>
  );
};
