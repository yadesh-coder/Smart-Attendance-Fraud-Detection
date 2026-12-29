import React, { useState, useEffect } from 'react';
import { useNavigate } from 'react-router-dom';
import { Card } from '../../components/common/Card';
import { EmptyState } from '../../components/common/EmptyState';
import { Button } from '../../components/common/Button';
import { StatusBadge } from '../../components/common/StatusBadge';
import { WireframeTerrain } from '../../components/brand/WireframeTerrain';
import { facultyService } from '../../services/facultyService';
import { Radio, Plus, Clock, AlertCircle, QrCode, ChevronRight, ShieldAlert, BookOpen, Users } from 'lucide-react';

export const FacultyDashboard = () => {
  const navigate = useNavigate();
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState(null);

  const [activeSessions, setActiveSessions] = useState([]);
  const [upcomingSessions, setUpcomingSessions] = useState([]);
  const [students, setStudents] = useState([]);
  const [subjects, setSubjects] = useState([]);
  const [fraudAlerts, setFraudAlerts] = useState([]);
  const [analytics, setAnalytics] = useState(null);

  const loadDashboard = async (forceRefresh = false) => {
    setError(null);
    try {
      const [sessionsRes, studentsRes, subjectsRes, alertsRes, analyticsRes] =
        await Promise.allSettled([
          facultyService.getFacultySessions({ forceRefresh }),
          facultyService.getAssignedStudents(),
          facultyService.getFacultySubjects(),
          facultyService.getFacultyFraudAlerts(),
          facultyService.getFacultyAnalytics(),
        ]);

      if (sessionsRes.status === 'fulfilled') {
        const all = sessionsRes.value || [];
        setActiveSessions(all.filter((s) => s.status === 'LIVE' || s.status === 'ACTIVE'));
        setUpcomingSessions(all.filter((s) => s.status === 'SCHEDULED' || s.status === 'CREATED'));
      }
      if (studentsRes.status === 'fulfilled') {
        setStudents(studentsRes.value || []);
      }
      if (subjectsRes.status === 'fulfilled') {
        setSubjects(subjectsRes.value || []);
      }
      if (alertsRes.status === 'fulfilled') {
        setFraudAlerts(alertsRes.value || []);
      }
      if (analyticsRes.status === 'fulfilled') {
        setAnalytics(analyticsRes.value || null);
      }

      const allFailed = [sessionsRes, studentsRes, subjectsRes, alertsRes, analyticsRes].every(
        (r) => r.status === 'rejected'
      );
      if (allFailed) {
        setError('Failed to connect to faculty services. Please verify backend API status.');
      }
    } catch {
      setError('Failed to connect to faculty services. Please verify backend API status.');
    } finally {
      setLoading(false);
    }
  };

  useEffect(() => {
    let isMounted = true;
    setLoading(true);
    loadDashboard(true).finally(() => {
      if (!isMounted) return;
    });
    const timer = setInterval(() => {
      if (document.visibilityState === 'visible') {
        loadDashboard(true);
      }
    }, 15000);
    const onVisible = () => {
      if (document.visibilityState === 'visible') {
        loadDashboard(true);
      }
    };
    window.addEventListener('focus', onVisible);
    document.addEventListener('visibilitychange', onVisible);
    return () => {
      isMounted = false;
      clearInterval(timer);
      window.removeEventListener('focus', onVisible);
      document.removeEventListener('visibilitychange', onVisible);
    };
  }, []);

  const primaryLive = activeSessions[0] || null;

  return (
    <div className="space-y-6">
      <div className="flex flex-col sm:flex-row sm:items-end justify-between gap-3">
        <div>
          <p className="text-[11px] font-semibold uppercase tracking-[0.16em] text-[#D4FF00]">
            Faculty Overview
          </p>
          <h1 className="font-display text-2xl sm:text-[30px] font-bold tracking-tight text-[#F5F5F5] mt-0.5">
            Faculty Workspace
          </h1>
          <p className="text-[13px] text-[#858B92] mt-1">
            Launch attendance sessions, monitor live class participation, and review flagged attempts.
          </p>
        </div>
        {!loading && activeSessions.length > 0 && (
          <Button
            variant="outline"
            size="md"
            icon={<Plus className="w-4 h-4" />}
            onClick={() => navigate('/faculty/sessions/create')}
            className="shrink-0"
          >
            New Session
          </Button>
        )}
      </div>

      {error && (
        <div className="p-4 rounded-xl bg-[#F87171]/10 border border-[#F87171]/35 text-[#F87171] text-xs flex items-center justify-between gap-3">
          <div className="flex items-center gap-2">
            <AlertCircle className="w-4 h-4 shrink-0" />
            <span>{error}</span>
          </div>
          <Button variant="outline" size="sm" onClick={loadDashboard}>
            Retry
          </Button>
        </div>
      )}

      {/* Typography-driven KPI Strip with consistent Lucide icons */}
      <div className="grid grid-cols-2 lg:grid-cols-4 bg-[#14171A] border border-[#272A2E] rounded-2xl divide-y lg:divide-y-0 lg:divide-x divide-[#232629] overflow-hidden">
        <div className="p-5 flex items-start justify-between gap-3">
          <div>
            <p className="text-[11px] font-medium uppercase tracking-[0.12em] text-[#9CA3AF]">
              Active Live
            </p>
            <p className="font-display text-3xl sm:text-[34px] font-bold text-[#D4FF00] tabular-nums mt-1.5 leading-none">
              {loading ? '—' : activeSessions.length}
            </p>
          </div>
          <div className="w-8 h-8 rounded-lg bg-[#191F09] border border-[#D4FF00]/20 text-[#D4FF00] flex items-center justify-center shrink-0">
            <Radio className="w-4 h-4" />
          </div>
        </div>
        <div className="p-5 flex items-start justify-between gap-3">
          <div>
            <p className="text-[11px] font-medium uppercase tracking-[0.12em] text-[#9CA3AF]">
              Students in Roster
            </p>
            <p className="font-display text-3xl sm:text-[34px] font-bold text-[#F5F5F5] tabular-nums mt-1.5 leading-none">
              {loading ? '—' : students.length}
            </p>
          </div>
          <div className="w-8 h-8 rounded-lg bg-[#1D2024] border border-[#2A2E33] text-[#D4D4D8] flex items-center justify-center shrink-0">
            <Users className="w-4 h-4" />
          </div>
        </div>
        <div className="p-5 flex items-start justify-between gap-3">
          <div>
            <p className="text-[11px] font-medium uppercase tracking-[0.12em] text-[#9CA3AF]">
              Assigned Subjects
            </p>
            <p className="font-display text-3xl sm:text-[34px] font-bold text-[#F5F5F5] tabular-nums mt-1.5 leading-none">
              {loading ? '—' : subjects.length}
            </p>
          </div>
          <div className="w-8 h-8 rounded-lg bg-[#1D2024] border border-[#2A2E33] text-[#D4D4D8] flex items-center justify-center shrink-0">
            <BookOpen className="w-4 h-4" />
          </div>
        </div>
        <div className="p-5 flex items-start justify-between gap-3">
          <div>
            <p className="text-[11px] font-medium uppercase tracking-[0.12em] text-[#9CA3AF]">
              Fraud Flags
            </p>
            <p
              className={`font-display text-3xl sm:text-[34px] font-bold tabular-nums mt-1.5 leading-none ${
                !loading && fraudAlerts.length > 0 ? 'text-[#F59E0B]' : 'text-[#F5F5F5]'
              }`}
            >
              {loading ? '—' : fraudAlerts.length}
            </p>
          </div>
          <div
            className={`w-8 h-8 rounded-lg border flex items-center justify-center shrink-0 ${
              !loading && fraudAlerts.length > 0
                ? 'bg-[#F59E0B]/12 border-[#F59E0B]/30 text-[#F59E0B]'
                : 'bg-[#1D2024] border-[#2A2E33] text-[#D4D4D8]'
            }`}
          >
            <ShieldAlert className="w-4 h-4" />
          </div>
        </div>
      </div>

      {/* Active Classroom Panel */}
      <section className="relative overflow-hidden rounded-2xl border border-[#272A2E] bg-[#14171A] p-6">
        <div
          aria-hidden="true"
          className="absolute inset-y-0 right-0 w-full sm:w-[62%] pointer-events-none"
          style={{
            maskImage: 'linear-gradient(to left, black 45%, transparent 100%)',
            WebkitMaskImage: 'linear-gradient(to left, black 45%, transparent 100%)',
          }}
        >
          <WireframeTerrain
            variant="hero"
            opacity={primaryLive ? 0.52 : 0.42}
            className="w-full h-full"
          />
        </div>

        <div className="relative z-10">
          {loading && !primaryLive && upcomingSessions.length === 0 ? (
            <div className="py-6 space-y-3">
              <div className="h-4 w-32 rounded bg-[#25282B] animate-pulse" />
              <div className="h-7 w-72 rounded bg-[#25282B] animate-pulse" />
            </div>
          ) : activeSessions.length === 0 && upcomingSessions.length === 0 ? (
            <div className="flex flex-col sm:flex-row sm:items-center justify-between gap-4 py-2">
              <div className="space-y-1">
                <div className="inline-flex items-center gap-2 text-[11px] font-semibold uppercase tracking-[0.14em] text-[#858B92]">
                  <Radio className="w-3.5 h-3.5" />
                  <span>No Active Session</span>
                </div>
                <h2 className="font-display text-xl font-bold text-[#F5F5F5]">
                  Ready to start or schedule a class
                </h2>
                <p className="text-xs text-[#A1A1AA]">
                  Launch a live session now or schedule in advance — scheduled sessions activate automatically at start time.
                </p>
              </div>
              <Button
                variant="primary"
                size="md"
                icon={<Plus className="w-4 h-4" />}
                onClick={() => navigate('/faculty/sessions/create')}
                className="shrink-0"
              >
                Create Session
              </Button>
            </div>
          ) : (
            <div className="space-y-4">
              {activeSessions.map((session) => (
                <div
                  key={session.id}
                  className="flex flex-col sm:flex-row sm:items-center justify-between gap-4 py-2 border-b border-[#25282B] last:border-b-0 last:pb-0"
                >
                  <div className="space-y-1.5 min-w-0">
                    <div className="flex flex-wrap items-center gap-2.5">
                      <span className="font-mono text-xs font-semibold text-[#D4FF00]">
                        {session.subjectCode}
                      </span>
                      <StatusBadge status={session.status} />
                    </div>
                    <h2 className="font-display text-xl sm:text-2xl font-bold text-[#F5F5F5] truncate">
                      {session.subjectName}
                    </h2>
                    <div className="flex flex-wrap items-center gap-4 text-xs text-[#A1A1AA]">
                      <span className="inline-flex items-center gap-1.5 font-mono tabular-nums text-[#F5F5F5]">
                        <Clock className="w-3.5 h-3.5 text-[#D4FF00]" />
                        {session.date} · {session.startTime} – {session.endTime} IST
                      </span>
                      <span className="tabular-nums">
                        Attended:{' '}
                        <strong className="text-[#F5F5F5]">
                          {session.attendedCount ?? 0} /{' '}
                          {session.eligibleCountAvailable === false || session.totalStudents === null || session.totalStudents === undefined
                            ? 'Unavailable'
                            : session.totalStudents}
                        </strong>
                      </span>
                    </div>
                  </div>
                  <Button
                    variant="primary"
                    size="md"
                    icon={<QrCode className="w-4 h-4" />}
                    onClick={() => navigate(`/faculty/sessions/${session.id}#qr`)}
                    className="shrink-0"
                  >
                    Open QR Screen
                  </Button>
                </div>
              ))}
              {upcomingSessions.map((session) => (
                <div
                  key={session.id}
                  className="flex flex-col sm:flex-row sm:items-center justify-between gap-4 py-2 border-b border-[#25282B] last:border-b-0 last:pb-0"
                >
                  <div className="space-y-1.5 min-w-0">
                    <div className="flex flex-wrap items-center gap-2.5">
                      <span className="font-mono text-xs font-semibold text-[#60A5FA]">
                        {session.subjectCode}
                      </span>
                      <StatusBadge status={session.status} />
                    </div>
                    <h2 className="font-display text-lg font-bold text-[#F5F5F5] truncate">
                      {session.subjectName}
                    </h2>
                    <div className="flex flex-wrap items-center gap-4 text-xs text-[#A1A1AA]">
                      <span className="inline-flex items-center gap-1.5 font-mono tabular-nums text-[#E4E4E7]">
                        <Clock className="w-3.5 h-3.5 text-[#60A5FA]" />
                        {session.date} · {session.startTime} – {session.endTime} IST
                      </span>
                      <span>
                        {session.status === 'SCHEDULED' ? 'Starts automatically at scheduled time' : 'Legacy unstarted session'}
                      </span>
                    </div>
                  </div>
                  <Button
                    variant="outline"
                    size="md"
                    onClick={() => navigate(`/faculty/sessions/${session.id}`)}
                    className="shrink-0"
                  >
                    Manage Session
                  </Button>
                </div>
              ))}
            </div>
          )}
        </div>
      </section>

      {/* Subjects & Fraud Alerts (items-start avoids stretching shorter card into empty space) */}
      <div className="grid grid-cols-1 lg:grid-cols-12 gap-5 items-start">
        <Card
          className="lg:col-span-6"
          title="My Assigned Subjects"
          subtitle="Courses linked to your faculty profile"
          action={
            <button
              type="button"
              onClick={() => navigate('/faculty/subjects')}
              className="inline-flex items-center gap-1 text-xs font-semibold text-[#D4FF00] hover:underline cursor-pointer"
            >
              <span>Manage</span>
              <ChevronRight className="w-3.5 h-3.5" />
            </button>
          }
        >
          {loading ? (
            <div className="py-6 space-y-2">
              {[1, 2].map((i) => <div key={i} className="h-12 rounded-xl bg-[#1D2022] animate-pulse" />)}
            </div>
          ) : subjects.length === 0 ? (
            <EmptyState
              title="No subjects mapped"
              description="No subject courses are mapped to your faculty account."
              actionLabel="Add Subject"
              onAction={() => navigate('/faculty/subjects/add')}
              icon={<BookOpen className="w-5 h-5" />}
            />
          ) : (
            <div className="divide-y divide-[#25282B]">
              {subjects.map((sub) => (
                <div key={sub.id} className="py-3 flex items-center justify-between gap-3">
                  <div className="min-w-0">
                    <div className="flex items-center gap-2">
                      <span className="font-mono text-[11px] font-semibold text-[#D4FF00]">{sub.code}</span>
                      <p className="text-[13px] font-semibold text-[#F5F5F5] truncate">{sub.name}</p>
                    </div>
                    <p className="text-[11px] text-[#858B92] mt-0.5">
                      {sub.department} · Semester {sub.semester}
                    </p>
                  </div>
                  <Button
                    variant="outline"
                    size="sm"
                    onClick={() => navigate(`/faculty/subjects/${sub.id}`)}
                  >
                    Details
                  </Button>
                </div>
              ))}
            </div>
          )}
        </Card>

        <Card
          className="lg:col-span-6"
          title="Suspicious Attendance Flags"
          subtitle="Flagged biometric, GPS, device, or ML anomaly events"
          action={
            <button
              type="button"
              onClick={() => navigate('/faculty/fraud-alerts')}
              className="inline-flex items-center gap-1 text-xs font-semibold text-[#D4FF00] hover:underline cursor-pointer"
            >
              <span>All Alerts</span>
              <ChevronRight className="w-3.5 h-3.5" />
            </button>
          }
        >
          {loading ? (
            <div className="py-6 space-y-2">
              {[1, 2].map((i) => <div key={i} className="h-14 rounded-xl bg-[#1D2022] animate-pulse" />)}
            </div>
          ) : fraudAlerts.length === 0 ? (
            <EmptyState
              title="No proxy flags detected"
              description="No suspicious attendance attempts found in your classes."
              icon={<ShieldAlert className="w-5 h-5" />}
            />
          ) : (
            <div className="divide-y divide-[#25282B]">
              {fraudAlerts.slice(0, 5).map((alert, index) => {
                if (!alert || typeof alert !== 'object') return null;
                const rawType =
                  alert.anomalyType ||
                  alert.triggeredRules?.[0]?.ruleCode ||
                  (alert.mlAnomalyLabel === 'ANOMALOUS' ? 'ML_ANOMALY_DETECTED' : null) ||
                  alert.fraudStatus ||
                  alert.decision ||
                  'SECURITY_ALERT';
                const formattedType = String(rawType).trim().replace(/_/g, ' ') || 'Security Alert';
                const badgeStatus = alert.severity || alert.riskLevel || alert.fraudStatus || 'PENDING';
                const alertId = alert.id ?? alert.assessmentId ?? index;
                return (
                  <div key={alertId} className="py-3 flex items-center justify-between gap-4">
                    <div className="min-w-0 flex-1 space-y-1">
                      <p className="text-[13px] font-semibold text-[#F5F5F5] truncate">
                        {alert.studentName || 'Student'}{' '}
                        {alert.studentRoll ? (
                          <span className="font-mono text-[11px] font-normal text-[#9CA3AF]">
                            ({alert.studentRoll})
                          </span>
                        ) : null}
                      </p>
                      <p className="text-[11px] text-[#F59E0B] truncate">
                        {formattedType}
                      </p>
                    </div>
                    <div className="flex items-center gap-2.5 shrink-0">
                      <StatusBadge status={badgeStatus} />
                      <Button
                        variant="outline"
                        size="sm"
                        className="shrink-0"
                        onClick={() => navigate(`/faculty/fraud-alerts/${alertId}`)}
                      >
                        Investigate
                      </Button>
                    </div>
                  </div>
                );
              })}
            </div>
          )}
        </Card>
      </div>
    </div>
  );
};
