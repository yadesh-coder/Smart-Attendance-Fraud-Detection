import React, { useState, useEffect, useCallback, useRef } from 'react';
import { useParams, useNavigate, useLocation } from 'react-router-dom';
import { PageHeader } from '../../components/layout/PageHeader';
import { Card } from '../../components/common/Card';
import { Button } from '../../components/common/Button';
import { ConfirmDialog } from '../../components/common/ConfirmDialog';
import { isCloudDemoMode } from '../../components/common/CloudDemoRestrictionCard';
import { StatusBadge } from '../../components/common/StatusBadge';
import { SessionQRCode } from '../../components/common/SessionQRCode';
import { useToast } from '../../context/ToastContext';
import { attendanceService } from '../../services/attendanceService';
import { facultyService } from '../../services/facultyService';
import { apiClient } from '../../services/apiClient';
import {
  ArrowLeft,
  Play,
  StopCircle,
  Clock,
  Users,
  AlertCircle,
  RefreshCw,
  XCircle,
  FileBarChart2,
  MapPin,
} from 'lucide-react';

export const SessionDetails = () => {
  const { id } = useParams();
  const navigate = useNavigate();
  const location = useLocation();
  const { addToast } = useToast();
  const cloudDemo = isCloudDemoMode();

  const [session, setSession] = useState(null);
  const [eligibleStudentsCount, setEligibleStudentsCount] = useState(null);
  const [records, setRecords] = useState([]);
  const [loading, setLoading] = useState(true);
  const [participantsLoading, setParticipantsLoading] = useState(false);
  const [participantsError, setParticipantsError] = useState(null);
  const [error, setError] = useState(null);

  const [starting, setStarting] = useState(false);
  const [closing, setClosing] = useState(false);
  const [cancelling, setCancelling] = useState(false);
  const [showCloseModal, setShowCloseModal] = useState(false);
  const [showCancelModal, setShowCancelModal] = useState(false);
  const [qrTokenData, setQrTokenData] = useState({});

  const isMountedRef = useRef(true);
  const sessionReqSeqRef = useRef(0);
  const participantReqSeqRef = useRef(0);
  const sessionAbortRef = useRef(null);
  const participantAbortRef = useRef(null);
  const participantInFlightRef = useRef(false);
  const qrRef = useRef(null);
  const participantsRef = useRef(null);

  const loadParticipants = useCallback(async ({ silent = false } = {}) => {
    if (!id || participantInFlightRef.current) return;
    if (participantAbortRef.current) participantAbortRef.current.abort();
    const controller = new AbortController();
    participantAbortRef.current = controller;
    participantInFlightRef.current = true;
    const reqId = ++participantReqSeqRef.current;

    if (!silent && isMountedRef.current) {
      setParticipantsLoading(true);
      setParticipantsError(null);
    }
    try {
      const list = await facultyService.getSessionParticipants(id, {
        signal: controller.signal,
        throwOnError: true,
      });
      if (!isMountedRef.current || controller.signal.aborted || reqId !== participantReqSeqRef.current) return;
      setRecords(list || []);
      setParticipantsError(null);
    } catch (err) {
      if (err?.name === 'AbortError' || controller.signal.aborted || !isMountedRef.current || reqId !== participantReqSeqRef.current) return;
      if (!silent) {
        setParticipantsError(err?.message || 'Unable to load session participants.');
      }
    } finally {
      if (reqId === participantReqSeqRef.current) {
        participantInFlightRef.current = false;
        if (isMountedRef.current && !controller.signal.aborted) {
          setParticipantsLoading(false);
        }
      }
    }
  }, [id]);

  const fetchSessionData = useCallback(async ({ silent = false } = {}) => {
    if (!id) return;
    if (sessionAbortRef.current) sessionAbortRef.current.abort();
    const controller = new AbortController();
    sessionAbortRef.current = controller;
    const reqId = ++sessionReqSeqRef.current;

    if (!silent && isMountedRef.current) {
      setError(null);
    }

    loadParticipants({ silent });

    try {
      const sessionRes = await facultyService.getSessionById(id, {
        signal: controller.signal,
        throwOnError: true,
      });
      if (!isMountedRef.current || controller.signal.aborted || reqId !== sessionReqSeqRef.current) return;

      if (!sessionRes) {
        setError('Attendance session not found.');
        setSession(null);
        return;
      }

      setSession(sessionRes);
      if (sessionRes.subjectId) {
        apiClient
          .get(`/api/faculty/subjects/${encodeURIComponent(sessionRes.subjectId)}`, undefined, { signal: controller.signal })
          .then((subjectRes) => {
            if (!isMountedRef.current || controller.signal.aborted || reqId !== sessionReqSeqRef.current) return;
            const count = Number(subjectRes?.eligibleStudentsCount);
            if (subjectRes?.eligibleStudentsCount !== null && subjectRes?.eligibleStudentsCount !== undefined && Number.isFinite(count)) {
              setEligibleStudentsCount(count);
            }
          })
          .catch(() => {
            // Keep existing eligible count on transient error.
          });
      }
      const serverMs = sessionRes.serverNow ? new Date(sessionRes.serverNow).getTime() : NaN;
      const offsetMs = Number.isFinite(serverMs) ? serverMs - Date.now() : 0;
      setQrTokenData({
        token: sessionRes.qrToken || '',
        qrData: sessionRes.qrData || sessionRes.qrToken || '',
        issuedAt: sessionRes.qrIssuedAt || undefined,
        expiresAt: sessionRes.qrExpiresAt || undefined,
        rotationIntervalSeconds: sessionRes.qrRotationIntervalSeconds || 60,
        serverOffsetMs: offsetMs,
      });
    } catch (err) {
      if (err?.name === 'AbortError' || controller.signal.aborted || !isMountedRef.current || reqId !== sessionReqSeqRef.current) return;
      if (!silent) {
        const msg = err?.status === 408
          ? 'Request timed out while loading session details. Please try again.'
          : err?.status === 401
          ? 'Your session has expired. Please sign in again.'
          : err?.status === 403
          ? 'You do not have access to this attendance session.'
          : err?.status === 404
          ? 'Attendance session not found.'
          : err?.message || 'Unable to load session details.';
        setError(msg);
      }
    } finally {
      if (reqId === sessionReqSeqRef.current && isMountedRef.current && !controller.signal.aborted) {
        setLoading(false);
      }
    }
  }, [id, loadParticipants]);

  useEffect(() => {
    isMountedRef.current = true;
    setSession(null);
    setEligibleStudentsCount(null);
    setRecords([]);
    setLoading(true);
    setError(null);
    fetchSessionData({ silent: false });
    return () => {
      isMountedRef.current = false;
      if (sessionAbortRef.current) sessionAbortRef.current.abort();
      if (participantAbortRef.current) participantAbortRef.current.abort();
      participantInFlightRef.current = false;
    };
  }, [id, fetchSessionData]);

  // Honor action deep links (#qr, #code, #participants)
  useEffect(() => {
    if (loading || !session) return;
    if (location.hash === '#participants' && participantsRef.current) {
      participantsRef.current.scrollIntoView({ behavior: 'smooth', block: 'start' });
    } else if ((location.hash === '#qr' || location.hash === '#code') && qrRef.current) {
      qrRef.current.scrollIntoView({ behavior: 'smooth', block: 'start' });
    }
  }, [loading, session, location.hash]);

  // Poll automatically for SCHEDULED (auto-start) and LIVE (participants + QR rotation + auto-close).
  useEffect(() => {
    const st = String(session?.status || '').toUpperCase();
    if (!id || !session || !['SCHEDULED', 'LIVE', 'ACTIVE'].includes(st)) {
      return undefined;
    }
    const intervalMs = st === 'SCHEDULED' ? 10000 : 8000;
    const intervalId = setInterval(() => {
      if (document.visibilityState === 'visible') {
        fetchSessionData({ silent: true });
      }
    }, intervalMs);

    // Trigger immediate boundary refresh when scheduled start, QR expiry, or end arrives.
    let boundaryTimer = null;
    const boundaryIso = st === 'SCHEDULED' ? session.startAt : session.endAt;
    if (boundaryIso) {
      const waitMs = new Date(boundaryIso).getTime() - (Date.now() + (qrTokenData.serverOffsetMs || 0));
      if (waitMs > 0 && waitMs < 24 * 60 * 60 * 1000) {
        boundaryTimer = setTimeout(() => fetchSessionData({ silent: true }), waitMs + 500);
      }
    }

    let qrBoundaryTimer = null;
    if ((st === 'LIVE' || st === 'ACTIVE') && qrTokenData.expiresAt) {
      const qrWaitMs = new Date(qrTokenData.expiresAt).getTime() - (Date.now() + (qrTokenData.serverOffsetMs || 0));
      if (qrWaitMs >= 0 && qrWaitMs < 24 * 60 * 60 * 1000) {
        qrBoundaryTimer = setTimeout(() => fetchSessionData({ silent: true }), Math.max(200, qrWaitMs + 250));
      } else if (qrWaitMs < 0) {
        qrBoundaryTimer = setTimeout(() => fetchSessionData({ silent: true }), 250);
      }
    }

    const handleVisible = () => {
      if (document.visibilityState === 'visible') {
        fetchSessionData({ silent: true });
      }
    };
    window.addEventListener('focus', handleVisible);
    document.addEventListener('visibilitychange', handleVisible);

    return () => {
      clearInterval(intervalId);
      if (boundaryTimer) clearTimeout(boundaryTimer);
      if (qrBoundaryTimer) clearTimeout(qrBoundaryTimer);
      window.removeEventListener('focus', handleVisible);
      document.removeEventListener('visibilitychange', handleVisible);
    };
  }, [id, session?.status, session?.startAt, session?.endAt, qrTokenData.expiresAt, qrTokenData.serverOffsetMs, fetchSessionData]);

  const handleStartLegacySession = async () => {
    if (!id) return;
    setStarting(true);
    setError(null);
    try {
      const response = await attendanceService.startSession(id);
      if (response && response.success) {
        addToast('success', 'Session Live', 'Attendance session started.');
        await fetchSessionData({ silent: false });
      } else {
        await facultyService.startSession(id);
        addToast('success', 'Session Live', 'Attendance session started.');
        await fetchSessionData({ silent: false });
      }
    } catch (err) {
      setError(err?.data?.message || err?.message || 'Unable to start session.');
    } finally {
      setStarting(false);
    }
  };

  const handleConfirmCloseSession = async () => {
    if (!id) return;
    setClosing(true);
    setError(null);
    try {
      await attendanceService.closeSession(id);
      addToast('info', 'Session Closed', 'Attendance session closed.');
      setShowCloseModal(false);
      await fetchSessionData({ silent: false });
    } catch (err) {
      setError(err?.data?.message || err?.message || 'Unable to close session.');
    } finally {
      setClosing(false);
    }
  };

  const handleConfirmCancelSession = async () => {
    if (!id) return;
    setCancelling(true);
    setError(null);
    try {
      await facultyService.cancelSession(id);
      addToast('info', 'Session Cancelled', 'Session cancelled without marking students absent.');
      setShowCancelModal(false);
      await fetchSessionData({ silent: false });
    } catch (err) {
      setError(err?.data?.message || err?.message || 'Unable to cancel session.');
    } finally {
      setCancelling(false);
    }
  };

  if (loading) {
    return (
      <div className="py-16 text-center text-xs text-slate-400">
        Loading session details...
      </div>
    );
  }

  const st = String(session?.status || '').toUpperCase();
  const isLive = st === 'LIVE' || st === 'ACTIVE';
  const isClosed = st === 'CLOSED' || st === 'COMPLETED' || st === 'EXPIRED';
  const presentCount = Number(session?.attendedCount ?? 0);
  const finalizedAbsentCount = Number(session?.absentCount ?? 0);
  const totalStudentsCount = isClosed
    ? (session?.eligibleCountAvailable !== false && session?.totalStudents !== null && session?.totalStudents !== undefined
        ? Number(session.totalStudents)
        : eligibleStudentsCount)
    : eligibleStudentsCount;
  const absentCount = isLive
    ? (totalStudentsCount !== null ? Math.max(0, totalStudentsCount - presentCount) : null)
    : finalizedAbsentCount;

  return (
    <div className="space-y-6 max-w-5xl mx-auto">
      <div className="flex flex-col sm:flex-row sm:items-center justify-between gap-3">
        <div className="flex items-center space-x-3">
          <button
            onClick={() => navigate('/faculty/sessions')}
            className="p-2 text-slate-500 hover:text-slate-800 dark:hover:text-slate-200 rounded-lg border border-slate-200 dark:border-slate-800 cursor-pointer"
          >
            <ArrowLeft className="w-4 h-4" />
          </button>
          <PageHeader
            title={session ? `${session.subjectCode} - ${session.subjectName}` : 'Attendance Session'}
            subtitle="Scheduled lifecycle, dynamic QR broadcast, and live attendance participants."
          />
        </div>

        {session && (
          <div className="flex flex-wrap items-center gap-2">
            {st === 'CREATED' && (
              <Button
                variant="primary"
                size="sm"
                icon={starting ? <RefreshCw className="w-4 h-4 animate-spin" /> : <Play className="w-4 h-4" />}
                disabled={starting || cloudDemo}
                onClick={handleStartLegacySession}
              >
                {starting ? 'Starting...' : 'Start Session'}
              </Button>
            )}

            {['SCHEDULED', 'CREATED'].includes(st) && (
              <Button
                variant="danger"
                size="sm"
                icon={<XCircle className="w-4 h-4" />}
                disabled={cloudDemo}
                onClick={() => setShowCancelModal(true)}
              >
                Cancel Session
              </Button>
            )}

            {(st === 'LIVE' || st === 'ACTIVE') && (
              <Button
                variant="danger"
                size="sm"
                icon={<StopCircle className="w-4 h-4" />}
                disabled={cloudDemo}
                title={cloudDemo ? 'Available during a live demonstration.' : undefined}
                onClick={() => setShowCloseModal(true)}
              >
                Close Session
              </Button>
            )}

            {['CLOSED', 'COMPLETED', 'EXPIRED'].includes(st) && (
              <Button
                variant="outline"
                size="sm"
                icon={<FileBarChart2 className="w-4 h-4" />}
                onClick={() => navigate('/faculty/reports')}
              >
                View Attendance Report
              </Button>
            )}
          </div>
        )}
      </div>

      {error && (
        <div className="p-4 rounded-xl bg-red-50 dark:bg-red-950/50 border border-red-200 dark:border-red-800 text-red-700 dark:text-red-300 text-xs flex items-center justify-between">
          <div className="flex items-center space-x-2">
            <AlertCircle className="w-4 h-4 shrink-0" />
            <span>{error}</span>
          </div>
          <Button variant="outline" size="sm" onClick={() => fetchSessionData({ silent: false })}>
            Try Again
          </Button>
        </div>
      )}

      {!session ? (
        <Card>
          <div className="p-8 text-center text-slate-500 text-xs">
            Unable to load session details.
          </div>
        </Card>
      ) : (
        <div className="grid grid-cols-1 lg:grid-cols-3 gap-6">
          <div ref={qrRef} className="lg:col-span-1">
            <Card className="flex flex-col items-center text-center">
              <SessionQRCode
                sessionId={session.id}
                sessionToken={qrTokenData.token}
                qrData={qrTokenData.qrData}
                attendanceCode={session.attendanceCode}
                expiresAt={qrTokenData.expiresAt}
                qrRotationIntervalSeconds={qrTokenData.rotationIntervalSeconds || 60}
                serverOffsetMs={qrTokenData.serverOffsetMs || 0}
                endAt={session.endAt}
                endTime={session.endTime}
                sessionDate={session.sessionDate || session.date}
                status={st}
                onRefresh={() => fetchSessionData({ silent: false })}
                onQrExpire={() => fetchSessionData({ silent: true })}
              />
            </Card>
          </div>

          <Card className="lg:col-span-2" title="Attendance Session Parameters">
            <div className="space-y-6 text-xs">
              <div className="grid grid-cols-1 sm:grid-cols-2 gap-4 pb-4 border-b border-slate-100 dark:border-slate-800">
                <div>
                  <p className="text-slate-400 font-medium">Subject Code & Name</p>
                  <p className="font-bold text-slate-900 dark:text-slate-100 mt-0.5">
                    {session.subjectCode} - {session.subjectName}
                  </p>
                </div>

                <div>
                  <p className="text-slate-400 font-medium">Assigned Faculty</p>
                  <p className="font-bold text-slate-900 dark:text-slate-100 mt-0.5">
                    {session.facultyName || 'Faculty Member'}
                  </p>
                </div>

                <div>
                  <p className="text-slate-400 font-medium">Date & Schedule Window (IST)</p>
                  <p className="font-semibold text-slate-800 dark:text-slate-200 mt-0.5 flex items-center space-x-1 tabular-nums">
                    <Clock className="w-3.5 h-3.5 text-slate-400" />
                    <span>
                      {session.date || session.sessionDate} | {session.startTime} - {session.endTime}
                    </span>
                  </p>
                </div>

                <div>
                  <p className="text-slate-400 font-medium">Session Status</p>
                  <div className="mt-1.5 flex flex-col items-start gap-2">
                    <StatusBadge status={st} />
                    <div className="flex flex-wrap items-center gap-x-3 gap-y-1 text-[11px] font-medium tabular-nums">
                      <span className="whitespace-nowrap text-[#F5F5F5]">
                        Total Students:{' '}
                        <span className="font-mono font-bold">
                          {totalStudentsCount !== null ? totalStudentsCount : '—'}
                        </span>
                      </span>
                      <span className="whitespace-nowrap text-[#D4FF00]">
                        Present:{' '}
                        <span className="font-mono font-bold">
                          {presentCount}
                        </span>
                      </span>
                      <span
                        className={`whitespace-nowrap text-[#F87171]${isLive ? ' cursor-help underline decoration-dotted decoration-[#F87171]/60 underline-offset-4' : ''}`}
                        title={
                          isLive
                            ? 'Provisional count — attendance is still open. Remaining eligible students are not permanently marked absent until the session closes.'
                            : undefined
                        }
                      >
                        Absent:{' '}
                        <span className="font-mono font-bold">
                          {absentCount !== null ? absentCount : '—'}
                        </span>
                      </span>
                    </div>
                  </div>
                </div>

                <div>
                  <p className="text-slate-400 font-medium">Geofence Configuration</p>
                  <p className="font-semibold text-slate-800 dark:text-slate-200 mt-0.5 flex items-center gap-1.5">
                    <MapPin className="w-3.5 h-3.5 text-[#D4FF00]" />
                    <span>
                      Radius {Math.round(session.allowedRadiusMeters ?? 0)}m · Source: {session.locationSource || 'BROWSER_GPS'}
                    </span>
                  </p>
                </div>

                {(session.department || session.semester || session.section) && (
                  <div>
                    <p className="text-slate-400 font-medium">Classroom Group</p>
                    <p className="font-semibold text-slate-800 dark:text-slate-200 mt-0.5">
                      {session.department || '—'} · Sem {session.semester || '—'} · Sec {session.section || '—'}
                    </p>
                  </div>
                )}
              </div>

              <div className="p-3.5 rounded-xl border border-slate-200 dark:border-slate-800 bg-slate-50 dark:bg-slate-800/40 text-xs">
                {st === 'SCHEDULED' && (
                  <p className="font-semibold text-[#60A5FA]">
                    This session is scheduled for {session.date} at {session.startTime} IST. It is hidden from students and will automatically transition to LIVE at start time.
                  </p>
                )}
                {st === 'CREATED' && (
                  <p className="font-semibold text-slate-300">
                    Legacy unstarted session. Click Start Session to activate QR and manual code verification.
                  </p>
                )}
                {(st === 'LIVE' || st === 'ACTIVE') && (
                  <p className="font-bold text-emerald-400">
                    Attendance is currently open. Session closes automatically at {session.endTime} IST.
                  </p>
                )}
                {st === 'CLOSED' && (
                  <p className="font-semibold text-slate-400">
                    Attendance session closed. Active QR and manual codes have been invalidated.
                  </p>
                )}
                {st === 'CANCELLED' && (
                  <p className="font-semibold text-slate-400">
                    Session was cancelled. It will never start automatically and no students were marked absent.
                  </p>
                )}
                {st === 'MISSED_REVIEW' && (
                  <p className="font-semibold text-[#F59E0B]">
                    Scheduled window elapsed while the backend was offline. No students were automatically marked absent — please review and reschedule if needed.
                  </p>
                )}
              </div>

              <div ref={participantsRef}>
                <div className="flex items-center justify-between mb-3">
                  <h4 className="font-bold text-slate-900 dark:text-slate-100 flex items-center space-x-2">
                    <Users className="w-4 h-4 text-[#D4FF00]" />
                    <span>Session Participants ({records.length} Recorded)</span>
                  </h4>
                  {participantsLoading && (
                    <span className="text-[11px] text-slate-400">Refreshing participants...</span>
                  )}
                </div>

                {participantsError ? (
                  <div className="p-4 rounded-xl border border-amber-200 dark:border-amber-800 bg-amber-50 dark:bg-amber-950/40 text-amber-800 dark:text-amber-300 text-xs flex items-center justify-between">
                    <span>{participantsError}</span>
                    <Button variant="outline" size="sm" onClick={() => loadParticipants({ silent: false })}>
                      Retry
                    </Button>
                  </div>
                ) : participantsLoading && records.length === 0 ? (
                  <div className="p-6 text-center rounded-xl border border-dashed border-slate-200 dark:border-slate-800 text-slate-400 text-xs">
                    Loading participants...
                  </div>
                ) : records.length === 0 ? (
                  <div className="p-6 text-center rounded-xl border border-dashed border-slate-200 dark:border-slate-800 text-slate-400 text-xs">
                    No student participants recorded for this session yet.
                  </div>
                ) : (
                  <div className="overflow-x-auto rounded-lg border border-slate-200 dark:border-slate-800">
                    <table className="w-full text-left text-xs">
                      <thead>
                        <tr className="border-b border-slate-200 dark:border-slate-800 bg-slate-50 dark:bg-slate-800/50 text-slate-500 uppercase text-[10px]">
                          <th className="py-2.5 px-3 font-semibold">Student Name</th>
                          <th className="py-2.5 px-3 font-semibold">Roll / Student ID</th>
                          <th className="py-2.5 px-3 font-semibold">Dept / Sem / Sec</th>
                          <th className="py-2.5 px-3 font-semibold">Status</th>
                          <th className="py-2.5 px-3 text-right font-semibold">Time Marked</th>
                        </tr>
                      </thead>
                      <tbody className="divide-y divide-slate-100 dark:divide-slate-800 bg-white dark:bg-slate-900">
                        {records.map((r) => (
                          <tr key={r.id}>
                            <td className="py-2.5 px-3 font-bold text-slate-900 dark:text-slate-100">
                              {r.studentName || 'Student'}
                            </td>
                            <td className="py-2.5 px-3 font-mono text-slate-600 dark:text-slate-400">
                              {r.rollNumber || r.studentId || 'N/A'}
                            </td>
                            <td className="py-2.5 px-3 text-slate-600 dark:text-slate-400">
                              {r.department || 'N/A'} (Sem {r.semester || '-'} - Sec {r.section || '-'})
                            </td>
                            <td className="py-2.5 px-3">
                              <StatusBadge status={r.attendanceStatus || r.status || 'PRESENT'} />
                            </td>
                            <td className="py-2.5 px-3 text-right font-mono text-slate-500">
                              {r.time || 'N/A'}
                            </td>
                          </tr>
                        ))}
                      </tbody>
                    </table>
                  </div>
                )}
              </div>
            </div>
          </Card>
        </div>
      )}

      <ConfirmDialog
        isOpen={showCloseModal}
        onClose={() => !closing && setShowCloseModal(false)}
        onConfirm={handleConfirmCloseSession}
        title="Close Attendance Session?"
        message="Close this live session now? Active QR and manual codes will stop working immediately and remaining eligible students will be finalized as ABSENT."
        confirmLabel="Close Session"
        cancelLabel="Keep Open"
        isDanger={true}
        isLoading={closing}
      />

      <ConfirmDialog
        isOpen={showCancelModal}
        onClose={() => !cancelling && setShowCancelModal(false)}
        onConfirm={handleConfirmCancelSession}
        title="Cancel Attendance Session?"
        message="Cancel this session? It will never become LIVE automatically and no students will be marked absent."
        confirmLabel="Cancel Session"
        cancelLabel="Keep Session"
        isDanger={true}
        isLoading={cancelling}
      />
    </div>
  );
};
