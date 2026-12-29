import React, { useState, useEffect, useCallback, useRef } from 'react';
import { useNavigate } from 'react-router-dom';
import { PageHeader } from '../../components/layout/PageHeader';
import { Card } from '../../components/common/Card';
import { Button } from '../../components/common/Button';
import { Modal } from '../../components/common/Modal';
import { ConfirmDialog } from '../../components/common/ConfirmDialog';
import { CloudDemoBanner, isCloudDemoMode } from '../../components/common/CloudDemoRestrictionCard';
import { EmptyState } from '../../components/common/EmptyState';
import { SearchBar } from '../../components/tables/SearchBar';
import { DataTable } from '../../components/tables/DataTable';
import { StatusBadge } from '../../components/common/StatusBadge';
import { useToast } from '../../context/ToastContext';
import { attendanceService } from '../../services/attendanceService';
import { facultyService } from '../../services/facultyService';
import {
  Plus,
  Radio,
  Eye,
  Play,
  StopCircle,
  Edit,
  XCircle,
  QrCode,
  KeyRound,
  Users,
  FileBarChart2,
  AlertCircle,
  RefreshCw,
} from 'lucide-react';

function getTodayIstDate() {
  const parts = new Intl.DateTimeFormat('en-CA', {
    timeZone: 'Asia/Kolkata',
    year: 'numeric',
    month: '2-digit',
    day: '2-digit',
  }).formatToParts(new Date());
  const byType = Object.fromEntries(parts.map((p) => [p.type, p.value]));
  return `${byType.year}-${byType.month}-${byType.day}`;
}

export const AttendanceSessions = () => {
  const navigate = useNavigate();
  const { addToast } = useToast();
  const cloudDemo = isCloudDemoMode();

  const [sessions, setSessions] = useState([]);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState(null);
  const [search, setSearch] = useState('');

  // Edit modal
  const [editingSession, setEditingSession] = useState(null);
  const [editForm, setEditForm] = useState({
    sessionDate: '',
    startTime: '',
    endTime: '',
    allowedRadiusMeters: 100,
  });
  const [editError, setEditError] = useState(null);
  const [savingEdit, setSavingEdit] = useState(false);

  // Confirm Cancel / Close dialogs
  const [cancelTarget, setCancelTarget] = useState(null);
  const [cancelling, setCancelling] = useState(false);
  const [closeTarget, setCloseTarget] = useState(null);
  const [closing, setClosing] = useState(false);

  const inFlightRef = useRef(false);
  const mountedRef = useRef(true);

  const fetchSessions = useCallback(async ({ forceRefresh = false, silent = false } = {}) => {
    if (inFlightRef.current) return;
    inFlightRef.current = true;
    if (!silent && mountedRef.current) {
      setError(null);
    }
    try {
      const data = await facultyService.getFacultySessions({ forceRefresh, throwOnError: true });
      if (!mountedRef.current) return;
      setSessions(data || []);
      setError(null);
    } catch (err) {
      if (!mountedRef.current || err?.name === 'AbortError') return;
      if (!silent) {
        setError(err?.message || 'Unable to load attendance sessions.');
      }
    } finally {
      inFlightRef.current = false;
      if (mountedRef.current) setLoading(false);
    }
  }, []);

  useEffect(() => {
    mountedRef.current = true;
    // Always fetch fresh state on return to Attendance Sessions so status transitions and actions stay accurate.
    fetchSessions({ forceRefresh: true, silent: false });

    const interval = setInterval(() => {
      if (document.visibilityState === 'visible') {
        fetchSessions({ forceRefresh: true, silent: true });
      }
    }, 15000);
    const onVisible = () => {
      if (document.visibilityState === 'visible') {
        fetchSessions({ forceRefresh: true, silent: true });
      }
    };
    window.addEventListener('focus', onVisible);
    document.addEventListener('visibilitychange', onVisible);
    return () => {
      mountedRef.current = false;
      clearInterval(interval);
      window.removeEventListener('focus', onVisible);
      document.removeEventListener('visibilitychange', onVisible);
    };
  }, [fetchSessions]);

  const handleStartLegacySession = async (id, e) => {
    e.stopPropagation();
    try {
      const res = await attendanceService.startSession(id);
      if (res?.success || res?.sessionToken) {
        addToast('success', 'Session Live', 'Attendance session started.');
        navigate(`/faculty/sessions/${id}`);
      } else {
        await facultyService.startSession(id);
        addToast('success', 'Session Live', 'Attendance session started.');
        navigate(`/faculty/sessions/${id}`);
      }
    } catch (err) {
      addToast('error', 'Start Failed', err?.data?.message || err?.message || 'Unable to start session.');
    }
  };

  const handleConfirmClose = async () => {
    if (!closeTarget) return;
    setClosing(true);
    try {
      await attendanceService.closeSession(closeTarget.id);
      addToast('info', 'Session Closed', `${closeTarget.subjectCode} attendance session closed.`);
      setCloseTarget(null);
      await fetchSessions({ forceRefresh: true, silent: false });
    } catch (err) {
      addToast('error', 'Close Failed', err?.data?.message || err?.message || 'Unable to close session.');
    } finally {
      setClosing(false);
    }
  };

  const handleConfirmCancel = async () => {
    if (!cancelTarget) return;
    setCancelling(true);
    try {
      await facultyService.cancelSession(cancelTarget.id);
      addToast('info', 'Session Cancelled', `${cancelTarget.subjectCode} session cancelled without marking students absent.`);
      setCancelTarget(null);
      await fetchSessions({ forceRefresh: true, silent: false });
    } catch (err) {
      addToast('error', 'Cancel Failed', err?.data?.message || err?.message || 'Unable to cancel session.');
    } finally {
      setCancelling(false);
    }
  };

  const openEditModal = (session, e) => {
    e.stopPropagation();
    setEditError(null);
    setEditForm({
      sessionDate: session.sessionDate || session.date || getTodayIstDate(),
      startTime: (session.startTime || '').slice(0, 5),
      endTime: (session.endTime || '').slice(0, 5),
      allowedRadiusMeters: session.allowedRadiusMeters ?? 100,
    });
    setEditingSession(session);
  };

  const handleSaveEdit = async (e) => {
    e.preventDefault();
    if (!editingSession) return;
    setEditError(null);

    if (!editForm.sessionDate || !editForm.startTime || !editForm.endTime) {
      setEditError('Date, start time, and end time are required.');
      return;
    }
    if (editForm.endTime <= editForm.startTime) {
      setEditError('End time must be later than start time.');
      return;
    }
    const endEpoch = new Date(`${editForm.sessionDate}T${editForm.endTime}:00+05:30`).getTime();
    if (Number.isNaN(endEpoch) || endEpoch <= Date.now()) {
      setEditError('Cannot save a session that has already ended (IST).');
      return;
    }
    const radius = Number(editForm.allowedRadiusMeters);
    if (!Number.isFinite(radius) || radius < 10 || radius > 500) {
      setEditError('Attendance radius must be between 10 and 500 meters.');
      return;
    }

    setSavingEdit(true);
    try {
      await facultyService.updateSession(editingSession.id, {
        sessionDate: editForm.sessionDate,
        startTime: editForm.startTime,
        endTime: editForm.endTime,
        allowedRadiusMeters: radius,
      });
      addToast('success', 'Session Updated', 'Scheduled session updated successfully.');
      setEditingSession(null);
      await fetchSessions({ forceRefresh: true, silent: false });
    } catch (err) {
      setEditError(err?.data?.message || err?.message || 'Failed to update session.');
    } finally {
      setSavingEdit(false);
    }
  };

  const filteredSessions = sessions.filter((s) => {
    const q = search.trim().toLowerCase();
    if (!q) return true;
    return (
      (s.subjectCode || '').toLowerCase().includes(q) ||
      (s.subjectName || '').toLowerCase().includes(q) ||
      (s.status || '').toLowerCase().includes(q)
    );
  });

  const columns = [
    {
      header: 'Subject',
      cell: (s) => (
        <div>
          <p className="font-bold text-xs text-slate-900 dark:text-slate-100">
            {s.subjectCode} - {s.subjectName}
          </p>
          {s.facultyName && (
            <p className="text-[11px] text-slate-500">By {s.facultyName}</p>
          )}
        </div>
      ),
    },
    {
      header: 'Date (IST)',
      cell: (s) => (
        <span className="text-xs font-medium text-slate-700 dark:text-slate-300 tabular-nums">
          {s.date || s.sessionDate || '—'}
        </span>
      ),
    },
    {
      header: 'Start Time',
      cell: (s) => (
        <span className="text-xs font-mono text-slate-600 dark:text-slate-300 tabular-nums">
          {s.startTime}
        </span>
      ),
    },
    {
      header: 'End Time',
      cell: (s) => (
        <span className="text-xs font-mono text-slate-600 dark:text-slate-300 tabular-nums">
          {s.endTime}
        </span>
      ),
    },
    {
      header: 'Status',
      cell: (s) => <StatusBadge status={s.status} />,
    },
    {
      header: 'Actions',
      cell: (s) => {
        const st = String(s.status || '').toUpperCase();
        return (
          <div className="flex flex-wrap items-center gap-1.5" onClick={(e) => e.stopPropagation()}>
            {st === 'SCHEDULED' && (
              <>
                <Button
                  variant="outline"
                  size="sm"
                  icon={<Eye className="w-3.5 h-3.5" />}
                  onClick={() => navigate(`/faculty/sessions/${s.id}`)}
                >
                  View Details
                </Button>
                <Button
                  variant="outline"
                  size="sm"
                  icon={<Edit className="w-3.5 h-3.5" />}
                  disabled={cloudDemo}
                  onClick={(e) => openEditModal(s, e)}
                >
                  Edit
                </Button>
                <Button
                  variant="danger"
                  size="sm"
                  icon={<XCircle className="w-3.5 h-3.5" />}
                  disabled={cloudDemo}
                  onClick={() => setCancelTarget(s)}
                >
                  Cancel
                </Button>
              </>
            )}

            {st === 'CREATED' && (
              <>
                <Button
                  variant="outline"
                  size="sm"
                  icon={<Eye className="w-3.5 h-3.5" />}
                  onClick={() => navigate(`/faculty/sessions/${s.id}`)}
                >
                  View Details
                </Button>
                <Button
                  variant="primary"
                  size="sm"
                  icon={<Play className="w-3.5 h-3.5" />}
                  disabled={cloudDemo}
                  onClick={(e) => handleStartLegacySession(s.id, e)}
                >
                  Start
                </Button>
                <Button
                  variant="danger"
                  size="sm"
                  icon={<XCircle className="w-3.5 h-3.5" />}
                  disabled={cloudDemo}
                  onClick={() => setCancelTarget(s)}
                >
                  Cancel
                </Button>
              </>
            )}

            {(st === 'LIVE' || st === 'ACTIVE') && (
              <>
                <Button
                  variant="primary"
                  size="sm"
                  icon={<Eye className="w-3.5 h-3.5" />}
                  onClick={() => navigate(`/faculty/sessions/${s.id}`)}
                >
                  View Session
                </Button>
                <Button
                  variant="danger"
                  size="sm"
                  icon={<StopCircle className="w-3.5 h-3.5" />}
                  disabled={cloudDemo}
                  title={cloudDemo ? 'Available during a live demonstration.' : undefined}
                  onClick={() => setCloseTarget(s)}
                >
                  Close
                </Button>
              </>
            )}

            {(st === 'CLOSED' || st === 'COMPLETED' || st === 'EXPIRED') && (
              <>
                <Button
                  variant="outline"
                  size="sm"
                  icon={<Eye className="w-3.5 h-3.5" />}
                  onClick={() => navigate(`/faculty/sessions/${s.id}`)}
                >
                  View Details
                </Button>
                <Button
                  variant="outline"
                  size="sm"
                  icon={<FileBarChart2 className="w-3.5 h-3.5" />}
                  onClick={() => navigate('/faculty/reports')}
                >
                  Attendance Report
                </Button>
              </>
            )}

            {!['SCHEDULED', 'CREATED', 'LIVE', 'ACTIVE', 'CLOSED', 'COMPLETED', 'EXPIRED'].includes(st) && (
              <Button
                variant="outline"
                size="sm"
                icon={<Eye className="w-3.5 h-3.5" />}
                onClick={() => navigate(`/faculty/sessions/${s.id}`)}
              >
                View Details
              </Button>
            )}
          </div>
        );
      },
    },
  ];

  return (
    <div className="space-y-6">
      <PageHeader
        title="Attendance Sessions"
        subtitle="Schedule classes in advance, monitor live QR broadcasts, and manage completed or cancelled sessions."
        action={
          <Button
            variant="primary"
            size="sm"
            icon={<Plus className="w-4 h-4" />}
            disabled={cloudDemo}
            title={cloudDemo ? 'Available during a live demonstration.' : undefined}
            onClick={() => navigate('/faculty/sessions/create')}
          >
            Create Session
          </Button>
        }
      />

      {cloudDemo && (
        <CloudDemoBanner compact feature="Session creation, editing, cancellation, and closure" />
      )}

      {error && (
        <div className="p-4 rounded-xl bg-red-50 dark:bg-red-950/50 border border-red-200 dark:border-red-800 text-red-700 dark:text-red-300 text-xs flex items-center justify-between">
          <div className="flex items-center space-x-2">
            <AlertCircle className="w-4 h-4 shrink-0" />
            <span>{error}</span>
          </div>
          <Button
            variant="outline"
            size="sm"
            icon={<RefreshCw className="w-3.5 h-3.5" />}
            onClick={() => fetchSessions({ forceRefresh: true, silent: false })}
          >
            Try Again
          </Button>
        </div>
      )}

      <Card padding={false}>
        <div className="p-4 border-b border-slate-200 dark:border-slate-800 flex flex-col sm:flex-row sm:items-center justify-between gap-3">
          <SearchBar
            value={search}
            onChange={setSearch}
            placeholder="Search sessions by subject code, name, or status..."
          />
          <Button
            variant="ghost"
            size="sm"
            icon={<RefreshCw className="w-3.5 h-3.5" />}
            onClick={() => fetchSessions({ forceRefresh: true, silent: false })}
          >
            Refresh
          </Button>
        </div>

        {loading ? (
          <div className="py-12 text-center text-xs text-slate-400">Loading sessions...</div>
        ) : filteredSessions.length === 0 ? (
          <EmptyState
            title="No attendance sessions available."
            description="You have not created or scheduled any attendance sessions yet."
            actionLabel="Create Session"
            onAction={() => navigate('/faculty/sessions/create')}
            icon={<Radio className="w-8 h-8" />}
          />
        ) : (
          <DataTable
            data={filteredSessions}
            columns={columns}
            keyExtractor={(s) => s.id}
          />
        )}
      </Card>

      {/* Edit Scheduled Session Modal */}
      <Modal
        isOpen={Boolean(editingSession)}
        onClose={() => !savingEdit && setEditingSession(null)}
        title="Edit Attendance Session"
        subtitle={editingSession ? `${editingSession.subjectCode} - ${editingSession.subjectName} (IST)` : ''}
        maxWidth="md"
      >
        <form onSubmit={handleSaveEdit} className="space-y-4">
          {editError && (
            <div className="p-3 rounded-lg bg-[#F87171]/10 border border-[#F87171]/35 text-[#F87171] text-xs flex items-start gap-2">
              <AlertCircle className="w-4 h-4 shrink-0 mt-0.5" />
              <span>{editError}</span>
            </div>
          )}
          <div>
            <label className="block text-xs font-semibold text-[#E4E4E7] mb-1">Session Date (IST)</label>
            <input
              type="date"
              value={editForm.sessionDate}
              onChange={(e) => setEditForm((prev) => ({ ...prev, sessionDate: e.target.value }))}
              required
              className="w-full px-3 py-2 text-xs rounded-lg border border-[#2A2E33] bg-[#0F1113] text-[#F5F5F5] focus:outline-none focus:ring-2 focus:ring-[#D4FF00]/25 focus:border-[#D4FF00]/70"
            />
          </div>
          <div className="grid grid-cols-2 gap-3">
            <div>
              <label className="block text-xs font-semibold text-[#E4E4E7] mb-1">Start Time (IST)</label>
              <input
                type="time"
                value={editForm.startTime}
                onChange={(e) => setEditForm((prev) => ({ ...prev, startTime: e.target.value }))}
                required
                className="w-full px-3 py-2 text-xs rounded-lg border border-[#2A2E33] bg-[#0F1113] text-[#F5F5F5] focus:outline-none focus:ring-2 focus:ring-[#D4FF00]/25 focus:border-[#D4FF00]/70"
              />
            </div>
            <div>
              <label className="block text-xs font-semibold text-[#E4E4E7] mb-1">End Time (IST)</label>
              <input
                type="time"
                value={editForm.endTime}
                onChange={(e) => setEditForm((prev) => ({ ...prev, endTime: e.target.value }))}
                required
                className="w-full px-3 py-2 text-xs rounded-lg border border-[#2A2E33] bg-[#0F1113] text-[#F5F5F5] focus:outline-none focus:ring-2 focus:ring-[#D4FF00]/25 focus:border-[#D4FF00]/70"
              />
            </div>
          </div>
          <div>
            <label className="block text-xs font-semibold text-[#E4E4E7] mb-1">Attendance Radius (metres)</label>
            <input
              type="number"
              min={10}
              max={500}
              step={5}
              value={editForm.allowedRadiusMeters}
              onChange={(e) => setEditForm((prev) => ({ ...prev, allowedRadiusMeters: e.target.value }))}
              required
              className="w-full px-3 py-2 text-xs rounded-lg border border-[#2A2E33] bg-[#0F1113] text-[#F5F5F5] tabular-nums focus:outline-none focus:ring-2 focus:ring-[#D4FF00]/25 focus:border-[#D4FF00]/70"
            />
          </div>
          <div className="flex justify-end gap-2 pt-3 border-t border-[#232629]">
            <Button type="button" variant="outline" size="sm" disabled={savingEdit} onClick={() => setEditingSession(null)}>
              Cancel
            </Button>
            <Button type="submit" variant="primary" size="sm" isLoading={savingEdit}>
              Save Changes
            </Button>
          </div>
        </form>
      </Modal>

      <ConfirmDialog
        isOpen={Boolean(cancelTarget)}
        onClose={() => !cancelling && setCancelTarget(null)}
        onConfirm={handleConfirmCancel}
        title="Cancel Attendance Session?"
        message={`Cancel ${cancelTarget?.subjectCode || ''} (${cancelTarget?.date || ''} ${cancelTarget?.startTime || ''}–${cancelTarget?.endTime || ''})? Cancelled sessions never start automatically and do not mark students absent.`}
        confirmLabel="Cancel Session"
        cancelLabel="Keep Session"
        isDanger={true}
        isLoading={cancelling}
      />

      <ConfirmDialog
        isOpen={Boolean(closeTarget)}
        onClose={() => !closing && setCloseTarget(null)}
        onConfirm={handleConfirmClose}
        title="Close Live Session?"
        message={`Close ${closeTarget?.subjectCode || ''} now? Active QR and manual codes will be invalidated immediately and eligible students without submissions will be finalized as ABSENT.`}
        confirmLabel="Close Session"
        cancelLabel="Keep Open"
        isDanger={true}
        isLoading={closing}
      />
    </div>
  );
};
