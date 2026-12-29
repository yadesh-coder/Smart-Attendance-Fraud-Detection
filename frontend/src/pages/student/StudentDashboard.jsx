import React, { useState, useEffect, useCallback, useRef, useMemo } from 'react';
import { useNavigate } from 'react-router-dom';
import { Card } from '../../components/common/Card';
import { Button } from '../../components/common/Button';
import { EmptyState } from '../../components/common/EmptyState';
import { StatusBadge } from '../../components/common/StatusBadge';
import { LiveSessionCard } from '../../components/student/LiveSessionCard';
import { WireframeTerrain } from '../../components/brand/WireframeTerrain';
import { useAuth } from '../../context/AuthContext';
import { useVerification } from '../../context/VerificationContext';
import { studentService } from '../../services/studentService';
import {
  Radio,
  CalendarCheck,
  ArrowRight,
  UserCheck,
  AlertCircle,
  RefreshCw,
  Clock,
  ScanFace,
  Smartphone,
  QrCode,
  KeyRound,
  ChevronRight,
  ChevronLeft,
} from 'lucide-react';

export const StudentDashboard = () => {
  const navigate = useNavigate();
  const { user, updateUser } = useAuth();
  const { setActiveSession, resetVerification } = useVerification();

  const [summary, setSummary] = useState(null);
  const [liveSessions, setLiveSessions] = useState([]);
  const [recentAttendance, setRecentAttendance] = useState([]);
  const [studentProfile, setStudentProfile] = useState(null);
  const [enrollmentStatus, setEnrollmentStatus] = useState(null);

  const [loading, setLoading] = useState(true);
  const [error, setError] = useState(null);
  const [selectedDate, setSelectedDate] = useState(null);
  const [calendarMonth, setCalendarMonth] = useState(null);

  const isMountedRef = useRef(true);
  const inFlightRef = useRef(false);
  const abortControllerRef = useRef(null);
  const requestSeqRef = useRef(0);
  const userSetupFlagRef = useRef(user?.isFirstTimeSetupComplete);
  userSetupFlagRef.current = user?.isFirstTimeSetupComplete;

  const filterActiveAndDedup = (list) => {
    const now = Date.now();
    const seen = new Set();
    const result = [];
    for (const s of list || []) {
      const st = String(s.status || '').toUpperCase();
      if (st !== 'LIVE' && st !== 'ACTIVE') continue;
      if (s.endAt) {
        const endEpoch = new Date(s.endAt).getTime();
        if (!Number.isNaN(endEpoch) && endEpoch <= now) continue;
      }
      const key = s.sessionId || s.id || `${s.subjectCode}_${s.date}_${s.startTime}_${s.endTime}`;
      if (!seen.has(key)) {
        seen.add(key);
        result.push(s);
      }
    }
    return result;
  };

  const fetchDashboardData = useCallback(async (showLoading = true) => {
    if (inFlightRef.current) return;
    if (abortControllerRef.current) {
      abortControllerRef.current.abort();
    }
    const controller = new AbortController();
    abortControllerRef.current = controller;
    inFlightRef.current = true;
    const reqId = ++requestSeqRef.current;

    if (showLoading && isMountedRef.current) {
      setLoading(true);
    }
    if (isMountedRef.current) {
      setError(null);
    }

    try {
      const [sessionsData, historyData, enrollmentStatusData, profileData] = await Promise.all([
        studentService.getStudentLiveSessions({ throwOnError: true, signal: controller.signal }),
        studentService.getStudentAttendanceHistory({ throwOnError: true, signal: controller.signal }),
        studentService.getEnrollmentStatus({ signal: controller.signal }),
        studentService.getStudentProfile({ signal: controller.signal }),
      ]);

      if (!isMountedRef.current || controller.signal.aborted || reqId !== requestSeqRef.current) return;

      const dedupedSessions = filterActiveAndDedup(sessionsData);
      const attended = (historyData || []).filter((r) => r.attendanceStatus === 'PRESENT').length;
      const total = (historyData || []).length;

      setSummary({
        attendancePercentage: total > 0 ? Math.round((attended / total) * 100) : 0,
        classesAttended: attended,
        classesMissed: total - attended,
        totalClasses: total,
        activeSessionsCount: dedupedSessions.length,
      });
      setLiveSessions(dedupedSessions);
      setRecentAttendance(historyData || []);
      setEnrollmentStatus(enrollmentStatusData);
      setStudentProfile(profileData);

      if (enrollmentStatusData && enrollmentStatusData.enrollmentCompleted !== userSetupFlagRef.current) {
        updateUser({ isFirstTimeSetupComplete: enrollmentStatusData.enrollmentCompleted });
      }
    } catch (err) {
      if (err?.name === 'AbortError' || controller.signal.aborted || !isMountedRef.current || reqId !== requestSeqRef.current) {
        return;
      }
      const msg = err?.status === 401
        ? 'Your session has expired. Please sign in again.'
        : err?.status === 403
        ? 'Access denied while loading student dashboard.'
        : err?.message || 'Failed to fetch student dashboard data from backend server.';
      setError(msg);
    } finally {
      if (reqId === requestSeqRef.current) {
        inFlightRef.current = false;
        if (isMountedRef.current && !controller.signal.aborted) {
          setLoading(false);
        }
      }
    }
  }, [updateUser]);

  useEffect(() => {
    isMountedRef.current = true;
    fetchDashboardData(true);
    const timer = setInterval(() => {
      if (document.visibilityState === 'visible') {
        fetchDashboardData(false);
      }
    }, 8000);
    const handleVisibilityOrFocus = () => {
      if (document.visibilityState === 'visible') {
        fetchDashboardData(false);
      }
    };
    window.addEventListener('focus', handleVisibilityOrFocus);
    document.addEventListener('visibilitychange', handleVisibilityOrFocus);

    return () => {
      isMountedRef.current = false;
      clearInterval(timer);
      window.removeEventListener('focus', handleVisibilityOrFocus);
      document.removeEventListener('visibilitychange', handleVisibilityOrFocus);
      if (abortControllerRef.current) {
        abortControllerRef.current.abort();
      }
      inFlightRef.current = false;
    };
  }, [fetchDashboardData]);

  // Immediate transition-boundary refresh when the earliest active session hits endAt.
  useEffect(() => {
    if (!liveSessions || liveSessions.length === 0) return undefined;
    let soonestMs = Infinity;
    const now = Date.now();
    for (const s of liveSessions) {
      if (!s.endAt) continue;
      const diff = new Date(s.endAt).getTime() - now;
      if (diff > 0 && diff < soonestMs) soonestMs = diff;
    }
    if (!Number.isFinite(soonestMs) || soonestMs > 24 * 60 * 60 * 1000) return undefined;
    const boundaryTimer = setTimeout(() => {
      setLiveSessions((prev) => prev.filter((s) => !s.endAt || new Date(s.endAt).getTime() > Date.now()));
      fetchDashboardData(false);
    }, soonestMs + 300);
    return () => clearTimeout(boundaryTimer);
  }, [liveSessions, fetchDashboardData]);

  const handleJoinSession = (session) => {
    if (session?.alreadySubmitted) return;
    resetVerification();
    setActiveSession(session);
    navigate('/student/verification/qr');
  };

  const isFaceRegistered = enrollmentStatus?.faceEnrollmentCompleted || studentProfile?.faceRegistered === true;
  const isDeviceRegistered = enrollmentStatus?.deviceRegistrationCompleted || studentProfile?.deviceRegistered === true;
  const isEnrollmentCompleted =
    enrollmentStatus?.enrollmentCompleted ||
    studentProfile?.enrollmentStatus === 'COMPLETED' ||
    (isFaceRegistered && isDeviceRegistered);
  const isSetupRequired = !loading && !error && !isEnrollmentCompleted;

  const primarySession = liveSessions[0] || null;

  // Build real calendar-style attendance data exclusively from API records
  const calendarData = useMemo(() => {
    const byDate = new Map();
    const months = new Set();
    for (const rec of recentAttendance || []) {
      const d = String(rec.date || '').slice(0, 10);
      if (!/^\d{4}-\d{2}-\d{2}$/.test(d)) continue;
      if (!byDate.has(d)) byDate.set(d, []);
      byDate.get(d).push(rec);
      months.add(d.slice(0, 7));
    }

    const sortedMonths = Array.from(months).sort();
    const now = new Date();
    const fallbackMonth = `${now.getFullYear()}-${String(now.getMonth() + 1).padStart(2, '0')}`;
    const activeMonthKey =
      calendarMonth && sortedMonths.includes(calendarMonth)
        ? calendarMonth
        : sortedMonths[sortedMonths.length - 1] || fallbackMonth;

    const [yStr, mStr] = activeMonthKey.split('-');
    const year = Number(yStr);
    const monthIndex = Number(mStr) - 1;
    const firstWeekday = new Date(year, monthIndex, 1).getDay();
    const daysInMonth = new Date(year, monthIndex + 1, 0).getDate();
    const monthLabel = new Date(year, monthIndex, 1).toLocaleString('en-US', {
      month: 'long',
      year: 'numeric',
    });

    const cells = [];
    for (let i = 0; i < firstWeekday; i++) cells.push(null);
    let recordedDaysInMonth = 0;

    for (let day = 1; day <= daysInMonth; day++) {
      const dateKey = `${year}-${String(monthIndex + 1).padStart(2, '0')}-${String(day).padStart(2, '0')}`;
      const recs = byDate.get(dateKey) || [];
      let status = 'NONE';
      if (recs.length > 0) {
        recordedDaysInMonth += 1;
        const statuses = recs.map((r) => String(r.attendanceStatus || r.status || '').toUpperCase());
        const hasPresent = statuses.includes('PRESENT');
        const hasPending = statuses.some((s) => s === 'PENDING' || s === 'PENDING_REVIEW' || s === 'SUSPICIOUS');
        const hasNegative = statuses.some((s) => s === 'ABSENT' || s === 'REJECTED');
        if (hasPresent && (hasPending || hasNegative)) status = 'MIXED';
        else if (hasPending) status = 'PENDING';
        else if (hasPresent) status = 'PRESENT';
        else if (hasNegative) status = 'ABSENT';
        else status = 'PENDING';
      }
      cells.push({ day, dateKey, status, records: recs });
    }

    const activeIdx = sortedMonths.indexOf(activeMonthKey);
    return {
      activeMonthKey,
      monthLabel,
      cells,
      recordedDaysInMonth,
      totalRecordedDays: byDate.size,
      prevMonth: activeIdx > 0 ? sortedMonths[activeIdx - 1] : null,
      nextMonth: activeIdx >= 0 && activeIdx < sortedMonths.length - 1 ? sortedMonths[activeIdx + 1] : null,
      byDate,
    };
  }, [recentAttendance, calendarMonth]);

  const selectedDayRecords = selectedDate ? calendarData.byDate.get(selectedDate) || [] : [];

  // Circular progress ring values — avoid misleading 0% when no attendance records exist
  const totalRecords = summary?.totalClasses ?? 0;
  const hasRecords = totalRecords > 0;
  const pct = summary?.attendancePercentage ?? null;
  const radius = 52;
  const circumference = 2 * Math.PI * radius;
  const dashOffset =
    hasRecords && pct !== null
      ? circumference - (Math.min(100, Math.max(0, pct)) / 100) * circumference
      : circumference;

  const studentMeta = [
    studentProfile?.rollNumber || user?.rollNumber || null,
    studentProfile?.department || user?.department || null,
    studentProfile?.semester ? `Sem ${studentProfile.semester}` : null,
    studentProfile?.section ? `Sec ${studentProfile.section}` : null,
  ]
    .filter(Boolean)
    .join(' · ');

  return (
    <div className="space-y-6">
      {/* Overview Heading + Actual Student Identification Details */}
      <div className="flex flex-col sm:flex-row sm:items-end justify-between gap-3">
        <div className="min-w-0">
          <p className="text-[11px] font-semibold uppercase tracking-[0.16em] text-[#D4FF00]">
            Student Overview
          </p>
          <h1 className="font-display text-2xl sm:text-[30px] font-bold tracking-tight text-[#F5F5F5] mt-0.5 truncate">
            {studentProfile?.name || user?.name || 'Student Dashboard'}
          </h1>
          {studentMeta && (
            <p className="text-xs text-[#858B92] mt-1 tabular-nums truncate">
              {studentMeta}
            </p>
          )}
        </div>
        {!loading && isEnrollmentCompleted && (
          <div className="flex items-center gap-2 text-[11px] shrink-0">
            <span className="inline-flex items-center gap-1.5 px-2.5 py-1 rounded-md border border-[#4ADE80]/25 bg-[#4ADE80]/10 text-[#4ADE80]">
              <ScanFace className="w-3.5 h-3.5" />
              <span>Face Ready</span>
            </span>
            <span className="inline-flex items-center gap-1.5 px-2.5 py-1 rounded-md border border-[#4ADE80]/25 bg-[#4ADE80]/10 text-[#4ADE80]">
              <Smartphone className="w-3.5 h-3.5" />
              <span>Device Bound</span>
            </span>
          </div>
        )}
      </div>

      {error && (
        <div className="p-4 rounded-xl bg-[#F87171]/10 border border-[#F87171]/35 text-[#F87171] text-xs flex items-center justify-between gap-3">
          <div className="flex items-center gap-2">
            <AlertCircle className="w-4 h-4 shrink-0" />
            <span>{error}</span>
          </div>
          <Button
            variant="outline"
            size="sm"
            icon={<RefreshCw className="w-3 h-3" />}
            onClick={() => fetchDashboardData(true)}
          >
            Retry
          </Button>
        </div>
      )}

      {/* Consolidated Enrollment Banner (Face + Device indicators + single Complete Setup CTA) */}
      {isSetupRequired && (
        <div className="p-5 rounded-2xl bg-[#14171A] border border-[#F59E0B]/35 flex flex-col lg:flex-row lg:items-center justify-between gap-4">
          <div className="flex items-start sm:items-center gap-3.5 min-w-0">
            <div className="p-2.5 rounded-xl bg-[#F59E0B]/12 border border-[#F59E0B]/25 text-[#F59E0B] shrink-0">
              <UserCheck className="w-5 h-5" />
            </div>
            <div className="min-w-0 space-y-1.5">
              <h2 className="font-display text-sm font-semibold text-[#F5F5F5]">
                Complete Enrollment Setup
              </h2>
              <p className="text-xs text-[#A1A1AA]">
                Finish both security checks below before joining live attendance sessions.
              </p>
              <div className="flex flex-wrap items-center gap-2 pt-0.5 text-[11px]">
                <span
                  className={`inline-flex items-center gap-1.5 px-2.5 py-1 rounded-md border ${
                    isFaceRegistered
                      ? 'border-[#4ADE80]/30 bg-[#4ADE80]/10 text-[#4ADE80]'
                      : 'border-[#F59E0B]/30 bg-[#F59E0B]/10 text-[#F59E0B]'
                  }`}
                >
                  <ScanFace className="w-3.5 h-3.5" />
                  <span>Face {isFaceRegistered ? 'Enrolled' : 'Pending'}</span>
                </span>
                <span
                  className={`inline-flex items-center gap-1.5 px-2.5 py-1 rounded-md border ${
                    isDeviceRegistered
                      ? 'border-[#4ADE80]/30 bg-[#4ADE80]/10 text-[#4ADE80]'
                      : 'border-[#F59E0B]/30 bg-[#F59E0B]/10 text-[#F59E0B]'
                  }`}
                >
                  <Smartphone className="w-3.5 h-3.5" />
                  <span>Device {isDeviceRegistered ? 'Bound' : 'Pending'}</span>
                </span>
              </div>
            </div>
          </div>
          <Button
            variant="primary"
            size="md"
            icon={<ArrowRight className="w-4 h-4" />}
            onClick={() => navigate('/student/first-time-setup')}
            className="shrink-0 w-full sm:w-auto"
          >
            Complete Setup
          </Button>
        </div>
      )}

      {/* A. LIVE CLASS HERO BANNER */}
      <section className="relative overflow-hidden rounded-2xl border border-[#272A2E] bg-[#14171A] p-6 sm:p-7">
        <WireframeTerrain
          variant="hero"
          opacity={primarySession ? 0.36 : 0.16}
          className="absolute right-0 bottom-0 w-full sm:w-[62%] h-[190px] sm:h-full"
        />

        <div className="relative z-10 flex flex-col md:flex-row md:items-end justify-between gap-6">
          {loading && !primarySession ? (
            <div className="space-y-3 py-3">
              <div className="h-4 w-28 rounded bg-[#25282B] animate-pulse" />
              <div className="h-8 w-64 rounded bg-[#25282B] animate-pulse" />
              <div className="h-4 w-48 rounded bg-[#25282B] animate-pulse" />
            </div>
          ) : primarySession ? (
            <>
              <div className="space-y-2.5 max-w-xl">
                <div className="inline-flex items-center gap-2 text-[11px] font-semibold uppercase tracking-[0.16em] text-[#D4FF00]">
                  <span className="w-2 h-2 rounded-full bg-[#D4FF00] animate-pulse" />
                  <span>Live Class</span>
                  {liveSessions.length > 1 && (
                    <span className="text-[#A1A1AA] font-normal">
                      · {liveSessions.length} active
                    </span>
                  )}
                </div>

                <div>
                  <span className="font-mono text-xs font-semibold text-[#A1A1AA] tracking-wider">
                    {primarySession.subjectCode}
                  </span>
                  <h2 className="font-display text-2xl sm:text-[32px] font-bold text-[#F5F5F5] tracking-tight leading-tight mt-0.5">
                    {primarySession.subjectName}
                  </h2>
                </div>

                <div className="flex flex-wrap items-center gap-4 text-xs text-[#A1A1AA]">
                  <span className="inline-flex items-center gap-1.5 font-mono tabular-nums text-[#F5F5F5]">
                    <Clock className="w-3.5 h-3.5 text-[#D4FF00]" />
                    {primarySession.startTime} – {primarySession.endTime}
                  </span>
                  {primarySession.facultyName && (
                    <span>Faculty: {primarySession.facultyName}</span>
                  )}
                  <span className="tabular-nums">{primarySession.date || 'Today'}</span>
                </div>
              </div>

              <div className="flex flex-wrap items-center gap-2.5 shrink-0">
                <Button
                  variant="primary"
                  size="lg"
                  disabled={!!primarySession.alreadySubmitted}
                  icon={<QrCode className="w-4 h-4" />}
                  onClick={() => handleJoinSession(primarySession)}
                >
                  {primarySession.alreadySubmitted ? `Recorded (${primarySession.attendanceStatus || 'SUBMITTED'})` : 'Scan QR / Join'}
                </Button>
                {!primarySession.alreadySubmitted && (
                  <Button
                    variant="outline"
                    size="lg"
                    icon={<KeyRound className="w-4 h-4" />}
                    onClick={() => {
                      resetVerification();
                      setActiveSession(primarySession);
                      navigate('/student/verification/qr');
                    }}
                  >
                    Enter Code
                  </Button>
                )}
              </div>
            </>
          ) : (
            <div className="flex flex-col sm:flex-row sm:items-center justify-between gap-4 w-full py-2">
              <div className="space-y-1.5">
                <div className="inline-flex items-center gap-2 text-[11px] font-semibold uppercase tracking-[0.16em] text-[#858B92]">
                  <Radio className="w-3.5 h-3.5" />
                  <span>No Live Session</span>
                </div>
                <h2 className="font-display text-xl sm:text-2xl font-bold text-[#F5F5F5] tracking-tight">
                  Waiting for your next class
                </h2>
                <p className="text-xs text-[#A1A1AA]">
                  Active attendance sessions for your enrolled subjects appear here automatically.
                </p>
              </div>
              <Button
                variant="outline"
                size="md"
                icon={<RefreshCw className="w-3.5 h-3.5" />}
                onClick={() => fetchDashboardData(false)}
                className="shrink-0"
              >
                Check Now
              </Button>
            </div>
          )}
        </div>
      </section>

      {/* Secondary Live Sessions (only when multiple are active) */}
      {liveSessions.length > 1 && (
        <div className="grid grid-cols-1 md:grid-cols-2 gap-4">
          {liveSessions.slice(1).map((session) => (
            <LiveSessionCard key={session.id} session={session} onJoinSession={handleJoinSession} />
          ))}
        </div>
      )}

      {/* B & C. ATTENDANCE OVERVIEW RING + REAL HEATMAP */}
      <div className="grid grid-cols-1 lg:grid-cols-12 gap-5">
        {/* Circular Progress Chart */}
        <Card className="lg:col-span-5" title="Attendance Overview" subtitle="From recorded class sessions">
          <div className="flex items-center gap-6 py-2">
            <div className="relative w-[132px] h-[132px] shrink-0">
              <svg className="w-full h-full -rotate-90" viewBox="0 0 124 124">
                <circle
                  cx="62"
                  cy="62"
                  r={radius}
                  fill="none"
                  stroke="#25282B"
                  strokeWidth="10"
                />
                <circle
                  cx="62"
                  cy="62"
                  r={radius}
                  fill="none"
                  stroke={
                    !hasRecords
                      ? '#25282B'
                      : pct >= 75
                      ? '#D4FF00'
                      : pct >= 50
                      ? '#F59E0B'
                      : '#F87171'
                  }
                  strokeWidth="10"
                  strokeLinecap="round"
                  strokeDasharray={circumference}
                  strokeDashoffset={loading ? circumference : dashOffset}
                  className="transition-[stroke-dashoffset] duration-500 ease-out"
                />
              </svg>
              <div className="absolute inset-0 flex flex-col items-center justify-center text-center">
                <span className="font-display text-[30px] font-bold text-[#F5F5F5] tabular-nums leading-none">
                  {loading || !hasRecords ? '—' : `${pct}%`}
                </span>
                <span className="text-[10px] font-medium text-[#858B92] uppercase tracking-wider mt-1">
                  {loading || hasRecords ? 'Present' : 'No records'}
                </span>
              </div>
            </div>

            <div className="flex-1 space-y-3 min-w-0">
              <div className="flex items-baseline justify-between border-b border-[#25282B] pb-2">
                <span className="text-xs text-[#A1A1AA]">Attended</span>
                <span className="font-display text-xl font-bold text-[#D4FF00] tabular-nums">
                  {loading ? '—' : summary?.classesAttended ?? 0}
                </span>
              </div>
              <div className="flex items-baseline justify-between border-b border-[#25282B] pb-2">
                <span className="text-xs text-[#A1A1AA]">Missed / Other</span>
                <span className="font-display text-xl font-bold text-[#F5F5F5] tabular-nums">
                  {loading ? '—' : summary?.classesMissed ?? 0}
                </span>
              </div>
              <div className="flex items-baseline justify-between">
                <span className="text-xs text-[#A1A1AA]">Total Records</span>
                <span className="font-display text-xl font-bold text-[#A1A1AA] tabular-nums">
                  {loading ? '—' : summary?.totalClasses ?? 0}
                </span>
              </div>
            </div>
          </div>
        </Card>

        {/* Structured Calendar-Style Attendance Heatmap (real records only) */}
        <Card
          className="lg:col-span-7"
          title="Attendance Activity"
          subtitle={
            calendarData.totalRecordedDays === 0
              ? 'No attendance recorded yet'
              : `${calendarData.totalRecordedDays} ${calendarData.totalRecordedDays === 1 ? 'day' : 'days'} with records`
          }
          action={
            <div className="flex items-center gap-2 text-xs">
              {calendarData.prevMonth && (
                <button
                  type="button"
                  onClick={() => {
                    setSelectedDate(null);
                    setCalendarMonth(calendarData.prevMonth);
                  }}
                  aria-label="Previous recorded month"
                  className="p-1.5 rounded-lg border border-[#272A2E] text-[#A1A1AA] hover:text-[#F5F5F5] hover:bg-[#1D2022] transition-colors cursor-pointer"
                >
                  <ChevronLeft className="w-3.5 h-3.5" />
                </button>
              )}
              <span className="font-medium text-[#E4E4E7] whitespace-nowrap">
                {calendarData.monthLabel}
              </span>
              {calendarData.nextMonth && (
                <button
                  type="button"
                  onClick={() => {
                    setSelectedDate(null);
                    setCalendarMonth(calendarData.nextMonth);
                  }}
                  aria-label="Next recorded month"
                  className="p-1.5 rounded-lg border border-[#272A2E] text-[#A1A1AA] hover:text-[#F5F5F5] hover:bg-[#1D2022] transition-colors cursor-pointer"
                >
                  <ChevronRight className="w-3.5 h-3.5" />
                </button>
              )}
            </div>
          }
        >
          {loading ? (
            <div className="h-[220px] rounded-xl bg-[#1D2022] animate-pulse" />
          ) : calendarData.totalRecordedDays === 0 ? (
            <div className="h-[164px] flex flex-col items-center justify-center text-center rounded-xl border border-dashed border-[#303236] px-4">
              <CalendarCheck className="w-6 h-6 text-[#9CA3AF] mb-2" />
              <p className="text-xs text-[#A1A1AA]">
                Your monthly attendance calendar will populate as sessions are recorded.
              </p>
            </div>
          ) : (
            <div className="space-y-4">
              {/* Weekday Labels */}
              <div className="grid grid-cols-7 gap-1.5 text-center">
                {['Sun', 'Mon', 'Tue', 'Wed', 'Thu', 'Fri', 'Sat'].map((wd) => (
                  <span
                    key={wd}
                    className="text-[11px] font-medium text-[#9CA3AF] pb-1"
                  >
                    {wd}
                  </span>
                ))}

                {calendarData.cells.map((cell, idx) => {
                  if (!cell) {
                    return <div key={`empty-${idx}`} className="h-9 sm:h-10" aria-hidden="true" />;
                  }

                  const isSelected = selectedDate === cell.dateKey;
                  const count = cell.records.length;

                  if (count === 0) {
                    return (
                      <div
                        key={cell.dateKey}
                        aria-label={`${cell.dateKey}: No records`}
                        title={`${cell.dateKey} · No records`}
                        className="h-9 sm:h-10 rounded-lg bg-[#181B1F] border border-[#232629] flex items-center justify-center text-[11px] font-mono text-[#6B7280] tabular-nums"
                      >
                        {cell.day}
                      </div>
                    );
                  }

                  let style = 'bg-[#F59E0B]/20 border-[#F59E0B]/60 text-[#FCD34D]';
                  if (cell.status === 'PRESENT') {
                    style = 'bg-[#D4FF00] border-[#D4FF00] text-[#0B0D0E] font-bold';
                  } else if (cell.status === 'ABSENT') {
                    style = 'bg-[#F87171]/22 border-[#F87171]/60 text-[#FCA5A5]';
                  } else if (cell.status === 'MIXED') {
                    style = 'bg-[#191F09] border-[#D4FF00]/70 text-[#D4FF00]';
                  }

                  const statusCounts = cell.records.reduce((acc, r) => {
                    const st = String(r.attendanceStatus || r.status || 'PENDING').toUpperCase();
                    acc[st] = (acc[st] || 0) + 1;
                    return acc;
                  }, {});
                  const breakdown = Object.entries(statusCounts)
                    .map(([k, v]) => `${v} ${k}`)
                    .join(', ');

                  return (
                    <button
                      key={cell.dateKey}
                      type="button"
                      onClick={() => setSelectedDate(isSelected ? null : cell.dateKey)}
                      aria-pressed={isSelected}
                      aria-label={`${cell.dateKey}: ${count} ${count === 1 ? 'session' : 'sessions'} (${breakdown})`}
                      title={`${cell.dateKey} · ${count} ${count === 1 ? 'session' : 'sessions'} (${breakdown})`}
                      className={`relative h-9 sm:h-10 rounded-lg border flex items-center justify-center text-[11px] font-mono tabular-nums transition-all cursor-pointer hover:brightness-110 ${style} ${
                        isSelected ? 'ring-2 ring-[#F5F5F5] ring-offset-1 ring-offset-[#14171A]' : ''
                      }`}
                    >
                      <span>{cell.day}</span>
                      {count > 1 && (
                        <span
                          aria-hidden="true"
                          className={`absolute -top-1 -right-1 min-w-[15px] h-[15px] px-0.5 rounded-full text-[9px] font-bold flex items-center justify-center border border-[#14171A] ${
                            cell.status === 'PRESENT'
                              ? 'bg-[#0B0D0E] text-[#D4FF00]'
                              : 'bg-[#F5F5F5] text-[#0B0D0E]'
                          }`}
                        >
                          {count}
                        </span>
                      )}
                    </button>
                  );
                })}
              </div>

              {/* Legend */}
              <div className="flex flex-wrap items-center gap-x-4 gap-y-2 pt-2 border-t border-[#232629] text-[11px] text-[#9CA3AF]">
                <span className="inline-flex items-center gap-1.5">
                  <i className="w-2.5 h-2.5 rounded-[3px] bg-[#181B1F] border border-[#232629]" />
                  No record
                </span>
                <span className="inline-flex items-center gap-1.5">
                  <i className="w-2.5 h-2.5 rounded-[3px] bg-[#D4FF00]" />
                  Present
                </span>
                <span className="inline-flex items-center gap-1.5">
                  <i className="w-2.5 h-2.5 rounded-[3px] bg-[#F59E0B]/70" />
                  Pending
                </span>
                <span className="inline-flex items-center gap-1.5">
                  <i className="w-2.5 h-2.5 rounded-[3px] bg-[#F87171]/60" />
                  Absent / Rejected
                </span>
                <span className="inline-flex items-center gap-1.5">
                  <i className="w-2.5 h-2.5 rounded-[3px] bg-[#191F09] border border-[#D4FF00]/70" />
                  Mixed
                </span>
              </div>

              {/* Accessible Selected Date Details */}
              {selectedDate && selectedDayRecords.length > 0 && (
                <div
                  role="region"
                  aria-label={`Attendance details for ${selectedDate}`}
                  className="rounded-xl bg-[#0E1113] border border-[#272A2E] p-3.5 space-y-2"
                >
                  <div className="flex items-center justify-between gap-2">
                    <p className="text-xs font-semibold text-[#F5F5F5] tabular-nums">
                      {selectedDate} · {selectedDayRecords.length}{' '}
                      {selectedDayRecords.length === 1 ? 'session' : 'sessions'}
                    </p>
                    <button
                      type="button"
                      onClick={() => setSelectedDate(null)}
                      className="text-[11px] text-[#9CA3AF] hover:text-[#F5F5F5] cursor-pointer"
                    >
                      Close
                    </button>
                  </div>
                  <div className="divide-y divide-[#1F2225]">
                    {selectedDayRecords.map((rec) => (
                      <div
                        key={rec.id}
                        onClick={() => navigate(`/student/attendance/${rec.id}`)}
                        className="py-2 flex items-center justify-between gap-3 text-xs cursor-pointer hover:text-[#D4FF00] transition-colors"
                      >
                        <div className="min-w-0">
                          <span className="font-mono text-[11px] text-[#D4FF00] mr-1.5">
                            {rec.subjectCode}
                          </span>
                          <span className="text-[#E4E4E7] truncate">{rec.subjectName}</span>
                          {rec.time && (
                            <span className="text-[#9CA3AF] font-mono text-[11px] ml-2 tabular-nums">
                              {rec.time}
                            </span>
                          )}
                        </div>
                        <StatusBadge status={rec.status || rec.attendanceStatus} />
                      </div>
                    ))}
                  </div>
                </div>
              )}
            </div>
          )}
        </Card>
      </div>

      {/* D. RECENT ATTENDANCE LOGS */}
      <Card
        title="Recent Attendance"
        subtitle="Latest recorded class verification outcomes"
        action={
          <button
            type="button"
            onClick={() => navigate('/student/attendance')}
            className="inline-flex items-center gap-1 text-xs font-semibold text-[#D4FF00] hover:underline cursor-pointer"
          >
            <span>View All</span>
            <ChevronRight className="w-3.5 h-3.5" />
          </button>
        }
      >
        {loading ? (
          <div className="space-y-2">
            {[1, 2, 3].map((i) => (
              <div key={i} className="h-14 rounded-xl bg-[#1D2022] animate-pulse" />
            ))}
          </div>
        ) : recentAttendance.length === 0 ? (
          <EmptyState
            title="No attendance records available"
            description="You have not marked attendance in any class sessions yet."
            icon={<CalendarCheck className="w-6 h-6" />}
          />
        ) : (
          <div className="divide-y divide-[#25282B]">
            {recentAttendance.slice(0, 6).map((record) => (
              <div
                key={record.id}
                onClick={() => navigate(`/student/attendance/${record.id}`)}
                className="flex items-center justify-between gap-4 py-3 px-2 -mx-2 rounded-xl hover:bg-[#1D2022] transition-colors cursor-pointer"
              >
                <div className="min-w-0">
                  <div className="flex items-center gap-2">
                    <span className="font-mono text-[11px] font-semibold text-[#D4FF00]">
                      {record.subjectCode}
                    </span>
                    <p className="text-[13px] font-semibold text-[#F5F5F5] truncate">
                      {record.subjectName}
                    </p>
                  </div>
                  <p className="text-[11px] text-[#858B92] tabular-nums mt-0.5">
                    {record.date}{record.time ? ` · ${record.time}` : ''}
                  </p>
                </div>
                <div className="flex items-center gap-3 shrink-0">
                  <StatusBadge status={record.status} />
                  <ChevronRight className="w-4 h-4 text-[#858B92] hidden sm:block" />
                </div>
              </div>
            ))}
          </div>
        )}
      </Card>
    </div>
  );
};
