import React, { useState, useEffect, useCallback, useRef } from 'react';
import { useNavigate } from 'react-router-dom';
import { PageHeader } from '../../components/layout/PageHeader';
import { Button } from '../../components/common/Button';
import { EmptyState } from '../../components/common/EmptyState';
import { LiveSessionCard } from '../../components/student/LiveSessionCard';
import { useVerification } from '../../context/VerificationContext';
import { attendanceService } from '../../services/attendanceService';
import { Radio, AlertCircle, RefreshCw } from 'lucide-react';

export const LiveSessions = () => {
  const navigate = useNavigate();
  const { setActiveSession, resetVerification } = useVerification();

  const [sessions, setSessions] = useState([]);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState(null);

  const isMountedRef = useRef(true);
  const inFlightRef = useRef(false);
  const abortControllerRef = useRef(null);
  const requestSeqRef = useRef(0);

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

  const fetchLiveSessions = useCallback(async (showLoading = true) => {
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
      const data = await attendanceService.getStudentLiveSessions({
        throwOnError: true,
        signal: controller.signal,
      });
      if (!isMountedRef.current || controller.signal.aborted || reqId !== requestSeqRef.current) return;
      setSessions(filterActiveAndDedup(data || []));
    } catch (err) {
      if (err?.name === 'AbortError' || controller.signal.aborted || !isMountedRef.current || reqId !== requestSeqRef.current) {
        return;
      }
      const msg = err?.status === 401
        ? 'Session expired. Please log in again.'
        : err?.status === 403
        ? 'Access denied while loading live sessions.'
        : err?.message || 'Unable to load live sessions.';
      setError(msg);
    } finally {
      if (reqId === requestSeqRef.current) {
        inFlightRef.current = false;
        if (isMountedRef.current && !controller.signal.aborted) {
          setLoading(false);
        }
      }
    }
  }, []);

  useEffect(() => {
    isMountedRef.current = true;
    fetchLiveSessions(true);
    const timer = setInterval(() => {
      if (document.visibilityState === 'visible') {
        fetchLiveSessions(false);
      }
    }, 8000);
    const handleVisibilityOrFocus = () => {
      if (document.visibilityState === 'visible') {
        fetchLiveSessions(false);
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
  }, [fetchLiveSessions]);

  // Immediately expire finished sessions at their exact endAt boundary without waiting for the next poll.
  useEffect(() => {
    if (!sessions || sessions.length === 0) return undefined;
    let soonestMs = Infinity;
    const now = Date.now();
    for (const s of sessions) {
      if (!s.endAt) continue;
      const diff = new Date(s.endAt).getTime() - now;
      if (diff > 0 && diff < soonestMs) soonestMs = diff;
    }
    if (!Number.isFinite(soonestMs) || soonestMs > 24 * 60 * 60 * 1000) return undefined;
    const boundaryTimer = setTimeout(() => {
      setSessions((prev) => prev.filter((s) => !s.endAt || new Date(s.endAt).getTime() > Date.now()));
      fetchLiveSessions(false);
    }, soonestMs + 300);
    return () => clearTimeout(boundaryTimer);
  }, [sessions, fetchLiveSessions]);

  const handleJoinSession = (session) => {
    if (session?.alreadySubmitted) return;
    resetVerification();
    setActiveSession(session);
    navigate('/student/verification/qr');
  };

  return (
    <div className="space-y-6">
      <PageHeader
        title="Live Attendance Sessions"
        subtitle="Active subject class sessions open for student attendance QR scanning."
      />

      {error && (
        <div className="p-4 rounded-xl bg-red-50 dark:bg-red-950/50 border border-red-200 dark:border-red-800 text-red-700 dark:text-red-300 text-xs flex items-center justify-between gap-3">
          <div className="flex items-center space-x-2">
            <AlertCircle className="w-4 h-4 shrink-0" />
            <span>{error}</span>
          </div>
          <Button
            variant="outline"
            size="sm"
            icon={<RefreshCw className="w-3 h-3" />}
            onClick={() => fetchLiveSessions(true)}
          >
            Try Again
          </Button>
        </div>
      )}

      {loading ? (
        <div className="py-16 text-center text-xs text-slate-400">
          Loading live sessions...
        </div>
      ) : sessions.length === 0 ? (
        <EmptyState
          title="No live attendance sessions available"
          description="There are currently no active attendance sessions broadcasting for your enrolled subjects."
          icon={<Radio className="w-8 h-8" />}
        />
      ) : (
        <div className="grid grid-cols-1 md:grid-cols-2 lg:grid-cols-3 gap-4">
          {sessions.map((session) => (
            <LiveSessionCard
              key={session.id}
              session={session}
              onJoinSession={handleJoinSession}
            />
          ))}
        </div>
      )}
    </div>
  );
};
