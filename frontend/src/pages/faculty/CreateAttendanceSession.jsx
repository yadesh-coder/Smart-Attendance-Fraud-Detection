import React, { useState, useEffect, useMemo } from 'react';
import { CloudDemoRestrictionCard, isCloudDemoMode } from '../../components/common/CloudDemoRestrictionCard';
import { useNavigate } from 'react-router-dom';
import { PageHeader } from '../../components/layout/PageHeader';
import { Card } from '../../components/common/Card';
import { Button } from '../../components/common/Button';
import { useToast } from '../../context/ToastContext';
import { attendanceService } from '../../services/attendanceService';
import { subjectService } from '../../services/subjectService';
import { facultyService } from '../../services/facultyService';
import { useHighAccuracyLocation } from '../../hooks/useHighAccuracyLocation';
import { ClassroomLocationPicker } from '../../components/faculty/ClassroomLocationPicker';
import {
  ArrowLeft,
  Plus,
  AlertCircle,
  RefreshCw,
  Navigation,
  MapPin,
  CheckCircle2,
  AlertTriangle,
  CalendarClock,
  Radio,
} from 'lucide-react';

const QUALITY_STYLES = {
  HIGH: 'border-[#4ADE80]/30 bg-[#4ADE80]/10 text-[#4ADE80]',
  MODERATE: 'border-[#D4FF00]/30 bg-[#191F09] text-[#D4FF00]',
  LOW: 'border-[#F59E0B]/30 bg-[#F59E0B]/10 text-[#F59E0B]',
  POOR: 'border-[#F87171]/35 bg-[#F87171]/12 text-[#F87171]',
  UNKNOWN: 'border-[#272A2E] bg-[#14171A] text-[#9CA3AF]',
};

function getNowIstParts(offsetMinutes = 0) {
  const dt = new Date(Date.now() + offsetMinutes * 60_000);
  const parts = new Intl.DateTimeFormat('en-CA', {
    timeZone: 'Asia/Kolkata',
    year: 'numeric',
    month: '2-digit',
    day: '2-digit',
    hour: '2-digit',
    minute: '2-digit',
    hour12: false,
  }).formatToParts(dt);
  const m = Object.fromEntries(parts.map((p) => [p.type, p.value]));
  const hour = m.hour === '24' ? '00' : m.hour;
  return {
    date: `${m.year}-${m.month}-${m.day}`,
    time: `${hour}:${m.minute}`,
  };
}

function addMinutesToTime(timeStr, minutes) {
  if (!timeStr || !/^\d{2}:\d{2}$/.test(timeStr)) return timeStr;
  const [h, m] = timeStr.split(':').map(Number);
  const total = Math.min(23 * 60 + 59, h * 60 + m + minutes);
  return `${String(Math.floor(total / 60)).padStart(2, '0')}:${String(total % 60).padStart(2, '0')}`;
}

function toIstEpoch(dateStr, timeStr) {
  if (!dateStr || !timeStr) return NaN;
  return new Date(`${dateStr}T${timeStr}:00+05:30`).getTime();
}

const CreateAttendanceSessionInner = () => {
  const navigate = useNavigate();
  const { addToast } = useToast();
  const gps = useHighAccuracyLocation({ timeoutMs: 20000, goodAccuracyMeters: 25, maxAccuracyMeters: 200 });

  const [subjects, setSubjects] = useState([]);
  const [loadingSubjects, setLoadingSubjects] = useState(true);
  const [subjectFetchError, setSubjectFetchError] = useState(null);

  const initialNow = useMemo(() => getNowIstParts(0), []);
  const initialEnd = useMemo(() => addMinutesToTime(initialNow.time, 60), [initialNow.time]);

  // 'NOW' | 'SCHEDULED'
  const [scheduleMode, setScheduleMode] = useState('NOW');
  const [formData, setFormData] = useState({
    subjectId: '',
    subjectCode: '',
    subjectName: '',
    sessionDate: initialNow.date,
    startTime: initialNow.time,
    endTime: initialEnd,
    durationMinutes: 60,
    allowedRadiusMeters: 100,
  });

  // Two authorized options: 'AUTO_GPS' | 'MANUAL_MAP'
  const [locationMode, setLocationMode] = useState('AUTO_GPS');
  const [manualPos, setManualPos] = useState(null);
  const [manualConfirmed, setManualConfirmed] = useState(false);
  const [confirmFutureAutoGps, setConfirmFutureAutoGps] = useState(false);

  const [isSubmitting, setIsSubmitting] = useState(false);
  const [error, setError] = useState(null);

  const loadSubjects = async () => {
    setLoadingSubjects(true);
    setSubjectFetchError(null);
    try {
      let list = await facultyService.getFacultySubjects();
      if (!list || list.length === 0) {
        list = await subjectService.getAllSubjects();
      }
      setSubjects(list || []);
      if (list && list.length > 0) {
        const first = list[0];
        setFormData((prev) => ({
          ...prev,
          subjectId: first.subjectId || first.code || first.id,
          subjectCode: first.code,
          subjectName: first.name,
        }));
      }
    } catch {
      setSubjectFetchError('Unable to load subjects from backend.');
    } finally {
      setLoadingSubjects(false);
    }
  };

  useEffect(() => {
    loadSubjects();
    gps.start();
    return () => {
      gps.cancel();
    };
  }, []);

  const isFutureScheduled = useMemo(() => {
    if (scheduleMode === 'SCHEDULED') return true;
    const startEpoch = toIstEpoch(formData.sessionDate, formData.startTime);
    return Number.isFinite(startEpoch) && startEpoch > Date.now() + 60_000;
  }, [scheduleMode, formData.sessionDate, formData.startTime]);

  const handleScheduleModeSwitch = (mode) => {
    setScheduleMode(mode);
    setError(null);
    setConfirmFutureAutoGps(false);
    if (mode === 'NOW') {
      const now = getNowIstParts(0);
      setFormData((prev) => ({
        ...prev,
        sessionDate: now.date,
        startTime: now.time,
        endTime: addMinutesToTime(now.time, Number(prev.durationMinutes) || 60),
      }));
      setLocationMode('AUTO_GPS');
      gps.start();
    } else {
      const tomorrow = getNowIstParts(24 * 60);
      setFormData((prev) => ({
        ...prev,
        sessionDate: prev.sessionDate > initialNow.date ? prev.sessionDate : tomorrow.date,
        startTime: '10:00',
        endTime: '10:30',
        durationMinutes: 30,
      }));
      // Do not assume today's physical location is tomorrow's classroom.
      gps.cancel();
      setLocationMode('MANUAL_MAP');
      setManualConfirmed(false);
    }
  };

  const handleSubjectChange = (e) => {
    const selectedVal = e.target.value;
    const sub = subjects.find(
      (s) => s.subjectId === selectedVal || String(s.id) === selectedVal || s.code === selectedVal
    );
    setFormData((prev) => ({
      ...prev,
      subjectId: sub ? sub.subjectId || sub.id || sub.code : selectedVal,
      subjectCode: sub ? sub.code : selectedVal,
      subjectName: sub ? sub.name : prev.subjectName,
    }));
  };

  const handleDurationPreset = (mins) => {
    const baseStart = scheduleMode === 'NOW' ? getNowIstParts(0).time : formData.startTime;
    const baseDate = scheduleMode === 'NOW' ? getNowIstParts(0).date : formData.sessionDate;
    setFormData((prev) => ({
      ...prev,
      sessionDate: baseDate,
      startTime: baseStart,
      durationMinutes: mins,
      endTime: addMinutesToTime(baseStart, mins),
    }));
  };

  const radiusNum = Math.max(10, Number(formData.allowedRadiusMeters) || 100);
  const hasPoorGpsRelativeToRadius =
    locationMode === 'AUTO_GPS' &&
    gps.accuracy !== null &&
    (gps.accuracy > radiusNum || gps.accuracy > 200);

  const canUseAutoGps =
    locationMode === 'AUTO_GPS' &&
    gps.status === 'ACQUIRED' &&
    gps.reading !== null &&
    gps.accuracy !== null &&
    gps.accuracy <= 200 &&
    (!isFutureScheduled || confirmFutureAutoGps);

  const canUseManualMap =
    locationMode === 'MANUAL_MAP' && manualPos !== null && manualConfirmed;

  const handleSubmit = async (e) => {
    e.preventDefault();
    if (isSubmitting) return;
    setError(null);

    if (!formData.subjectId && !formData.subjectCode) {
      setError('Subject is required.');
      return;
    }

    const effectiveNow = scheduleMode === 'NOW' ? getNowIstParts(0) : null;
    const submitDate = effectiveNow ? effectiveNow.date : formData.sessionDate;
    const submitStart = effectiveNow ? effectiveNow.time : formData.startTime;
    const submitEnd = effectiveNow ? addMinutesToTime(effectiveNow.time, Number(formData.durationMinutes) || 60) : formData.endTime;

    if (!submitDate || !submitStart || !submitEnd) {
      setError('Session date, start time, and end time (IST) are required.');
      return;
    }
    if (submitEnd <= submitStart) {
      setError('End time must be later than start time.');
      return;
    }
    const endEpoch = toIstEpoch(submitDate, submitEnd);
    if (!Number.isFinite(endEpoch) || endEpoch <= Date.now()) {
      setError('Cannot schedule an attendance session that has already ended (IST).');
      return;
    }
    if (radiusNum < 10 || radiusNum > 500) {
      setError('Attendance radius must be between 10 and 500 meters.');
      return;
    }

    if (!canUseAutoGps && !canUseManualMap) {
      setError(
        locationMode === 'MANUAL_MAP'
          ? 'Please select and explicitly confirm the classroom location on the map.'
          : isFutureScheduled && !confirmFutureAutoGps
          ? 'Confirm that you are inside the scheduled classroom or select the classroom location on the map.'
          : 'A reliable current GPS location (accuracy <= 200m) is required. Retry outdoors or select the classroom location on the map.'
      );
      return;
    }

    const locationPayload =
      locationMode === 'MANUAL_MAP'
        ? {
            latitude: manualPos.latitude,
            longitude: manualPos.longitude,
            locationAccuracyMeters: null,
            locationTimestamp: Date.now(),
            locationSource: 'MANUAL_MAP',
          }
        : {
            latitude: gps.reading.latitude,
            longitude: gps.reading.longitude,
            locationAccuracyMeters: gps.reading.accuracy,
            locationTimestamp: gps.reading.timestamp,
            locationSource: 'BROWSER_GPS',
          };

    setIsSubmitting(true);
    try {
      const payload = {
        subjectId: formData.subjectId || formData.subjectCode,
        subjectCode: formData.subjectCode,
        subjectName: formData.subjectName,
        sessionDate: submitDate,
        startTime: submitStart,
        endTime: submitEnd,
        durationMinutes: Number(formData.durationMinutes) || 60,
        allowedRadiusMeters: radiusNum,
        ...locationPayload,
      };

      let created = await facultyService.createSession(payload);
      if (!created) {
        created = await attendanceService.createSession(payload);
      }

      if (created && created.id) {
        gps.cancel();
        addToast(
          'success',
          created.status === 'SCHEDULED' ? 'Session Scheduled' : 'Session Live',
          created.status === 'SCHEDULED'
            ? `Scheduled for ${submitDate} ${submitStart}–${submitEnd} IST. It will start automatically.`
            : 'Attendance session is now LIVE for eligible students.'
        );
        navigate(`/faculty/sessions/${created.id}`);
      } else {
        setError('Unable to create session.');
      }
    } catch (err) {
      setError(err?.data?.message || err?.response?.data?.message || err?.message || 'Unable to create session.');
    } finally {
      setIsSubmitting(false);
    }
  };

  const elapsedSec = (gps.elapsedMs / 1000).toFixed(1);

  return (
    <div className="space-y-6 max-w-3xl mx-auto">
      <div className="flex items-center gap-3">
        <button
          type="button"
          onClick={() => navigate('/faculty/sessions')}
          aria-label="Back to sessions"
          className="p-2 text-[#A1A1AA] hover:text-[#F5F5F5] hover:bg-[#1A1D20] rounded-lg border border-[#272A2E] transition-colors cursor-pointer"
        >
          <ArrowLeft className="w-4 h-4" />
        </button>
        <PageHeader
          title="Create Session"
          subtitle="Start a live session now or schedule an upcoming class in Asia/Kolkata (IST)."
        />
      </div>

      {(error || subjectFetchError) && (
        <div className="p-4 rounded-xl bg-[#F87171]/10 border border-[#F87171]/35 text-[#F87171] text-xs flex items-center gap-2">
          <AlertCircle className="w-4 h-4 shrink-0" />
          <span>{error || subjectFetchError}</span>
        </div>
      )}

      <Card>
        <form onSubmit={handleSubmit} className="space-y-5">
          {/* Launch Mode Toggle */}
          <div className="grid grid-cols-2 gap-2 p-1 rounded-xl border border-[#272A2E] bg-[#0E1113]">
            <button
              type="button"
              onClick={() => handleScheduleModeSwitch('NOW')}
              className={`flex items-center justify-center gap-2 py-2.5 px-3 rounded-lg text-xs font-semibold transition-colors cursor-pointer ${
                scheduleMode === 'NOW'
                  ? 'bg-[#191F09] text-[#D4FF00] border border-[#D4FF00]/30'
                  : 'text-[#9CA3AF] hover:text-[#F5F5F5]'
              }`}
            >
              <Radio className="w-3.5 h-3.5" />
              <span>Start Now</span>
            </button>
            <button
              type="button"
              onClick={() => handleScheduleModeSwitch('SCHEDULED')}
              className={`flex items-center justify-center gap-2 py-2.5 px-3 rounded-lg text-xs font-semibold transition-colors cursor-pointer ${
                scheduleMode === 'SCHEDULED'
                  ? 'bg-[#191F09] text-[#D4FF00] border border-[#D4FF00]/30'
                  : 'text-[#9CA3AF] hover:text-[#F5F5F5]'
              }`}
            >
              <CalendarClock className="w-3.5 h-3.5" />
              <span>Schedule for Later</span>
            </button>
          </div>

          <div>
            <label className="block text-xs font-semibold text-[#E4E4E7] mb-1.5">
              Subject <span className="text-[#F87171]">*</span>
            </label>
            {loadingSubjects ? (
              <div className="p-2.5 rounded-lg border border-[#272A2E] bg-[#111315] text-xs text-[#9CA3AF]">
                Loading subjects...
              </div>
            ) : subjects.length > 0 ? (
              <select
                name="subjectId"
                value={formData.subjectId || formData.subjectCode}
                onChange={handleSubjectChange}
                required
                className="w-full px-3 py-2.5 text-xs rounded-lg border border-[#272A2E] bg-[#111315] text-[#F5F5F5] focus:outline-none focus:ring-2 focus:ring-[#D4FF00]/25 focus:border-[#D4FF00]/70"
              >
                {subjects.map((sub) => {
                  const val = sub.subjectId || sub.id || sub.code;
                  return (
                    <option key={val} value={val} className="bg-[#111315]">
                      {sub.code} - {sub.name} ({sub.department}{sub.semester ? ` · Sem ${sub.semester}` : ''}{sub.section ? `-${sub.section}` : ''})
                    </option>
                  );
                })}
              </select>
            ) : (
              <div className="p-3 rounded-lg border border-[#F59E0B]/30 bg-[#F59E0B]/10 text-xs text-[#FCD34D] flex items-center justify-between gap-2">
                <span>No subjects available.</span>
                <Button
                  type="button"
                  variant="outline"
                  size="sm"
                  onClick={loadSubjects}
                  icon={<RefreshCw className="w-3 h-3" />}
                >
                  Retry
                </Button>
              </div>
            )}
          </div>

          {/* Date & Time Controls (IST) */}
          {scheduleMode === 'NOW' ? (
            <div className="grid grid-cols-1 sm:grid-cols-2 gap-4">
              <div>
                <label className="block text-xs font-semibold text-[#E4E4E7] mb-1.5">
                  Session Duration <span className="text-[#F87171]">*</span>
                </label>
                <select
                  name="durationMinutes"
                  value={formData.durationMinutes}
                  onChange={(e) => handleDurationPreset(Number(e.target.value))}
                  required
                  className="w-full px-3 py-2.5 text-xs rounded-lg border border-[#272A2E] bg-[#111315] text-[#F5F5F5] focus:outline-none focus:ring-2 focus:ring-[#D4FF00]/25 focus:border-[#D4FF00]/70"
                >
                  <option value={15} className="bg-[#111315]">15 Minutes</option>
                  <option value={30} className="bg-[#111315]">30 Minutes</option>
                  <option value={45} className="bg-[#111315]">45 Minutes</option>
                  <option value={60} className="bg-[#111315]">60 Minutes (1 Hour)</option>
                  <option value={90} className="bg-[#111315]">90 Minutes (1.5 Hours)</option>
                  <option value={120} className="bg-[#111315]">120 Minutes (2 Hours)</option>
                </select>
                <p className="text-[11px] text-[#9CA3AF] mt-1">
                  Starts immediately in IST (LIVE) and closes automatically at end time.
                </p>
              </div>

              <div>
                <label className="block text-xs font-semibold text-[#E4E4E7] mb-1.5">
                  Attendance Radius (metres)
                </label>
                <input
                  type="number"
                  name="allowedRadiusMeters"
                  min={10}
                  max={500}
                  step={5}
                  value={formData.allowedRadiusMeters}
                  onChange={(e) => {
                    setFormData((prev) => ({ ...prev, allowedRadiusMeters: Number(e.target.value) }));
                    setManualConfirmed(false);
                  }}
                  className="w-full px-3 py-2.5 text-xs rounded-lg border border-[#272A2E] bg-[#111315] text-[#F5F5F5] tabular-nums focus:outline-none focus:ring-2 focus:ring-[#D4FF00]/25 focus:border-[#D4FF00]/70"
                />
                <p className="text-[11px] text-[#9CA3AF] mt-1">
                  Recommended classroom radius: 50–150m.
                </p>
              </div>
            </div>
          ) : (
            <div className="space-y-4">
              <div className="grid grid-cols-1 sm:grid-cols-3 gap-4">
                <div>
                  <label className="block text-xs font-semibold text-[#E4E4E7] mb-1.5">
                    Session Date (IST) <span className="text-[#F87171]">*</span>
                  </label>
                  <input
                    type="date"
                    name="sessionDate"
                    min={initialNow.date}
                    value={formData.sessionDate}
                    onChange={(e) => setFormData((prev) => ({ ...prev, sessionDate: e.target.value }))}
                    required
                    className="w-full px-3 py-2.5 text-xs rounded-lg border border-[#272A2E] bg-[#111315] text-[#F5F5F5] focus:outline-none focus:ring-2 focus:ring-[#D4FF00]/25 focus:border-[#D4FF00]/70"
                  />
                </div>
                <div>
                  <label className="block text-xs font-semibold text-[#E4E4E7] mb-1.5">
                    Start Time (IST) <span className="text-[#F87171]">*</span>
                  </label>
                  <input
                    type="time"
                    name="startTime"
                    value={formData.startTime}
                    onChange={(e) => setFormData((prev) => ({ ...prev, startTime: e.target.value }))}
                    required
                    className="w-full px-3 py-2.5 text-xs rounded-lg border border-[#272A2E] bg-[#111315] text-[#F5F5F5] focus:outline-none focus:ring-2 focus:ring-[#D4FF00]/25 focus:border-[#D4FF00]/70"
                  />
                </div>
                <div>
                  <label className="block text-xs font-semibold text-[#E4E4E7] mb-1.5">
                    End Time (IST) <span className="text-[#F87171]">*</span>
                  </label>
                  <input
                    type="time"
                    name="endTime"
                    value={formData.endTime}
                    onChange={(e) => setFormData((prev) => ({ ...prev, endTime: e.target.value }))}
                    required
                    className="w-full px-3 py-2.5 text-xs rounded-lg border border-[#272A2E] bg-[#111315] text-[#F5F5F5] focus:outline-none focus:ring-2 focus:ring-[#D4FF00]/25 focus:border-[#D4FF00]/70"
                  />
                </div>
              </div>

              <div className="grid grid-cols-1 sm:grid-cols-2 gap-4 items-end">
                <div className="space-y-1.5">
                  <span className="block text-[11px] font-medium text-[#9CA3AF]">Quick Duration Presets</span>
                  <div className="flex flex-wrap gap-1.5">
                    {[15, 30, 45, 60, 90, 120].map((m) => (
                      <button
                        key={m}
                        type="button"
                        onClick={() => handleDurationPreset(m)}
                        className="px-2.5 py-1.5 rounded-lg border border-[#272A2E] bg-[#111315] text-[11px] font-mono text-[#E4E4E7] hover:border-[#D4FF00]/50 hover:text-[#D4FF00] transition-colors cursor-pointer"
                      >
                        {m}m
                      </button>
                    ))}
                  </div>
                </div>
                <div>
                  <label className="block text-xs font-semibold text-[#E4E4E7] mb-1.5">
                    Attendance Radius (metres)
                  </label>
                  <input
                    type="number"
                    name="allowedRadiusMeters"
                    min={10}
                    max={500}
                    step={5}
                    value={formData.allowedRadiusMeters}
                    onChange={(e) => {
                      setFormData((prev) => ({ ...prev, allowedRadiusMeters: Number(e.target.value) }));
                      setManualConfirmed(false);
                    }}
                    className="w-full px-3 py-2.5 text-xs rounded-lg border border-[#272A2E] bg-[#111315] text-[#F5F5F5] tabular-nums focus:outline-none focus:ring-2 focus:ring-[#D4FF00]/25 focus:border-[#D4FF00]/70"
                  />
                </div>
              </div>

              <p className="text-[11px] text-[#9CA3AF]">
                All times use <strong className="text-[#E4E4E7]">Asia/Kolkata (IST)</strong>. Scheduled sessions remain hidden from students until the start time, activate automatically to LIVE, and close automatically at the end time.
              </p>
            </div>
          )}

          {/* Classroom Reference Location */}
          <div className="space-y-3 pt-2 border-t border-[#232629]">
            <div className="flex flex-col sm:flex-row sm:items-center justify-between gap-2">
              <label className="text-xs font-semibold text-[#F5F5F5]">
                Classroom Reference Location <span className="text-[#F87171]">*</span>
              </label>
              <div className="inline-flex rounded-lg border border-[#272A2E] bg-[#0E1113] p-0.5 text-xs">
                <button
                  type="button"
                  onClick={() => {
                    setLocationMode('AUTO_GPS');
                    setError(null);
                    setConfirmFutureAutoGps(false);
                    gps.start();
                  }}
                  className={`inline-flex items-center gap-1.5 px-3 py-1.5 rounded-md font-medium transition-colors cursor-pointer ${
                    locationMode === 'AUTO_GPS'
                      ? 'bg-[#191F09] text-[#D4FF00]'
                      : 'text-[#9CA3AF] hover:text-[#F5F5F5]'
                  }`}
                >
                  <Navigation className="w-3.5 h-3.5" />
                  <span>Use My Current Location</span>
                </button>
                <button
                  type="button"
                  onClick={() => {
                    gps.cancel();
                    setLocationMode('MANUAL_MAP');
                    setManualConfirmed(false);
                    setError(null);
                  }}
                  className={`inline-flex items-center gap-1.5 px-3 py-1.5 rounded-md font-medium transition-colors cursor-pointer ${
                    locationMode === 'MANUAL_MAP'
                      ? 'bg-[#191F09] text-[#D4FF00]'
                      : 'text-[#9CA3AF] hover:text-[#F5F5F5]'
                  }`}
                >
                  <MapPin className="w-3.5 h-3.5" />
                  <span>Select Classroom Location on Map</span>
                </button>
              </div>
            </div>

            {locationMode === 'AUTO_GPS' ? (
              <div className="rounded-xl border border-[#272A2E] bg-[#111315] p-4 space-y-3">
                <div className="flex flex-col sm:flex-row sm:items-center justify-between gap-3">
                  <div className="flex items-start gap-2.5">
                    {gps.isAcquiring ? (
                      <RefreshCw className="w-4 h-4 text-[#D4FF00] animate-spin shrink-0 mt-0.5" />
                    ) : gps.status === 'ACQUIRED' ? (
                      <CheckCircle2 className="w-4 h-4 text-[#4ADE80] shrink-0 mt-0.5" />
                    ) : (
                      <AlertTriangle className="w-4 h-4 text-[#F59E0B] shrink-0 mt-0.5" />
                    )}
                    <div className="space-y-1 text-xs">
                      <p className="font-semibold text-[#F5F5F5]">
                        {gps.isAcquiring
                          ? `Acquiring precise location... (${elapsedSec}s · ${gps.samplesCount} readings)`
                          : gps.status === 'ACQUIRED'
                          ? 'Classroom GPS acquired'
                          : gps.status === 'POOR_ACCURACY'
                          ? 'GPS accuracy is too low for a reliable reference'
                          : gps.errorMessage || 'Location not yet acquired'}
                      </p>
                      {gps.accuracy !== null && (
                        <div className="flex flex-wrap items-center gap-2 text-[11px] text-[#A1A1AA]">
                          <span className="tabular-nums">
                            Reported accuracy:{' '}
                            <strong className="text-[#F5F5F5]">±{Math.round(gps.accuracy)}m</strong>
                          </span>
                          <span className={`px-2 py-0.5 rounded border text-[10px] font-semibold uppercase ${QUALITY_STYLES[gps.quality] || QUALITY_STYLES.UNKNOWN}`}>
                            {gps.quality} quality
                          </span>
                        </div>
                      )}
                    </div>
                  </div>

                  <Button
                    type="button"
                    variant="outline"
                    size="sm"
                    icon={<RefreshCw className={`w-3.5 h-3.5 ${gps.isAcquiring ? 'animate-spin' : ''}`} />}
                    onClick={() => gps.start()}
                    disabled={gps.isAcquiring}
                    className="shrink-0"
                  >
                    {gps.isAcquiring ? 'Acquiring...' : 'Retry Location'}
                  </Button>
                </div>

                {isFutureScheduled && (
                  <label className="flex items-start gap-2.5 p-3 rounded-lg border border-[#F59E0B]/35 bg-[#F59E0B]/10 text-[#FCD34D] text-[11px] cursor-pointer">
                    <input
                      type="checkbox"
                      checked={confirmFutureAutoGps}
                      onChange={(e) => setConfirmFutureAutoGps(e.target.checked)}
                      className="mt-0.5 accent-[#D4FF00]"
                    />
                    <span>
                      Do not assume your current location is the future classroom. Check this box only to confirm that this device is currently inside the exact classroom for the scheduled session — otherwise switch to <strong>Select Classroom Location on Map</strong>.
                    </span>
                  </label>
                )}

                {hasPoorGpsRelativeToRadius && (
                  <div className="p-3 rounded-lg border border-[#F59E0B]/35 bg-[#F59E0B]/10 text-[#FCD34D] text-[11px] flex items-start gap-2">
                    <AlertTriangle className="w-4 h-4 shrink-0 mt-0.5" />
                    <span>
                      Your laptop/device accuracy (±{Math.round(gps.accuracy)}m) is larger than the configured {radiusNum}m radius.
                      Indoor Wi-Fi/IP positioning often shifts 100–200m from the actual classroom. Retry near a window or switch to{' '}
                      <strong>Select Classroom Location on Map</strong>.
                    </span>
                  </div>
                )}
              </div>
            ) : (
              <ClassroomLocationPicker
                initialCenter={
                  gps.reading
                    ? { latitude: gps.reading.latitude, longitude: gps.reading.longitude }
                    : null
                }
                radiusMeters={radiusNum}
                selectedPosition={manualPos}
                isConfirmed={manualConfirmed}
                onSelectPosition={(pos) => {
                  setManualPos(pos);
                  setManualConfirmed(false);
                }}
                onConfirm={() => {
                  if (manualPos) {
                    setManualConfirmed(true);
                    setError(null);
                  }
                }}
              />
            )}
          </div>

          <div className="pt-4 flex items-center justify-end gap-3 border-t border-[#232629]">
            <Button
              type="button"
              variant="outline"
              onClick={() => {
                gps.cancel();
                navigate('/faculty/sessions');
              }}
              disabled={isSubmitting}
            >
              Cancel
            </Button>
            <Button
              type="submit"
              variant="primary"
              icon={scheduleMode === 'SCHEDULED' ? <CalendarClock className="w-4 h-4" /> : <Plus className="w-4 h-4" />}
              isLoading={isSubmitting}
              disabled={
                isSubmitting ||
                (subjects.length === 0 && !formData.subjectCode) ||
                (!canUseAutoGps && !canUseManualMap)
              }
            >
              {isSubmitting
                ? 'Saving Session...'
                : scheduleMode === 'SCHEDULED'
                ? 'Schedule Attendance Session'
                : 'Create & Launch Live Session'}
            </Button>
          </div>
        </form>
      </Card>
    </div>
  );
};

export const CreateAttendanceSession = () =>
  isCloudDemoMode() ? (
    <CloudDemoRestrictionCard
      title="Create Attendance Session"
      subtitle="Session scheduling and classroom GPS setup."
      feature="Session creation and classroom GPS capture"
      backPath="/faculty/sessions"
      backLabel="Back to Sessions"
    />
  ) : (
    <CreateAttendanceSessionInner />
  );
