import React, { useState, useEffect } from 'react';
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
} from 'lucide-react';

const QUALITY_STYLES = {
  HIGH: 'border-[#4ADE80]/30 bg-[#4ADE80]/10 text-[#4ADE80]',
  MODERATE: 'border-[#D4FF00]/30 bg-[#191F09] text-[#D4FF00]',
  LOW: 'border-[#F59E0B]/30 bg-[#F59E0B]/10 text-[#F59E0B]',
  POOR: 'border-[#F87171]/35 bg-[#F87171]/12 text-[#F87171]',
  UNKNOWN: 'border-[#272A2E] bg-[#14171A] text-[#9CA3AF]',
};

const CreateAttendanceSessionInner = () => {
  const navigate = useNavigate();
  const { addToast } = useToast();
  const gps = useHighAccuracyLocation({ timeoutMs: 20000, goodAccuracyMeters: 25, maxAccuracyMeters: 200 });

  const [subjects, setSubjects] = useState([]);
  const [loadingSubjects, setLoadingSubjects] = useState(true);
  const [subjectFetchError, setSubjectFetchError] = useState(null);

  const [formData, setFormData] = useState({
    subjectId: '',
    subjectCode: '',
    subjectName: '',
    durationMinutes: 60,
    allowedRadiusMeters: 100,
  });

  // Two authorized options: 'AUTO_GPS' | 'MANUAL_MAP'
  const [locationMode, setLocationMode] = useState('AUTO_GPS');
  const [manualPos, setManualPos] = useState(null);
  const [manualConfirmed, setManualConfirmed] = useState(false);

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
  }, []);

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
    gps.accuracy <= 200;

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

    if (!canUseAutoGps && !canUseManualMap) {
      setError(
        locationMode === 'MANUAL_MAP'
          ? 'Please select and explicitly confirm the classroom location on the map.'
          : 'A reliable current GPS location (accuracy <= 200m) is required. Retry outdoors or select the classroom location on the map.'
      );
      return;
    }

    const locationPayload =
      locationMode === 'MANUAL_MAP'
        ? {
            latitude: manualPos.latitude,
            longitude: manualPos.longitude,
            locationAccuracyMeters: null, // Never fabricate GPS accuracy for manual map selection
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
        durationMinutes: formData.durationMinutes,
        allowedRadiusMeters: radiusNum,
        ...locationPayload,
      };

      let created = await facultyService.createSession(payload);
      if (!created) {
        created = await attendanceService.createSession(payload);
      }

      if (created && created.id) {
        addToast('success', 'Session Created', 'Attendance session created successfully.');
        navigate(`/faculty/sessions/${created.id}`);
      } else {
        setError('Unable to create session.');
      }
    } catch (err) {
      setError(err?.response?.data?.message || err?.message || 'Unable to create session.');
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
          subtitle="Configure subject, duration, attendance radius, and verified classroom reference location."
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
                      {sub.code} - {sub.name} ({sub.department})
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

          <div className="grid grid-cols-1 sm:grid-cols-2 gap-4">
            <div>
              <label className="block text-xs font-semibold text-[#E4E4E7] mb-1.5">
                Session Duration <span className="text-[#F87171]">*</span>
              </label>
              <select
                name="durationMinutes"
                value={formData.durationMinutes}
                onChange={(e) => setFormData((prev) => ({ ...prev, durationMinutes: Number(e.target.value) }))}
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
                Start time is initialized to the current server timestamp on launch.
              </p>
            </div>

            <div>
              <label className="block text-xs font-semibold text-[#E4E4E7] mb-1.5">
                Attendance Radius (metres)
              </label>
              <input
                type="number"
                name="allowedRadiusMeters"
                min={25}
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

          {/* Classroom Reference Location (Two Authorized Options) */}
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

                {hasPoorGpsRelativeToRadius && (
                  <div className="p-3 rounded-lg border border-[#F59E0B]/35 bg-[#F59E0B]/10 text-[#FCD34D] text-[11px] flex items-start gap-2">
                    <AlertTriangle className="w-4 h-4 shrink-0 mt-0.5" />
                    <span>
                      Your laptop/device accuracy (±{Math.round(gps.accuracy)}m) is larger than the configured {radiusNum}m radius.
                      Indoor Wi-Fi/IP positioning often shifts 100–200m from the actual classroom. Retry near a window or switch to{' '}
                      <strong>Select Classroom Location on Map</strong> to avoid rejecting students sitting beside you.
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
              onClick={() => navigate('/faculty/sessions')}
              disabled={isSubmitting}
            >
              Cancel
            </Button>
            <Button
              type="submit"
              variant="primary"
              icon={<Plus className="w-4 h-4" />}
              isLoading={isSubmitting}
              disabled={
                isSubmitting ||
                (subjects.length === 0 && !formData.subjectCode) ||
                (!canUseAutoGps && !canUseManualMap)
              }
            >
              {isSubmitting ? 'Creating Session...' : 'Create Attendance Session'}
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
      subtitle="Session creation and classroom GPS setup."
      feature="Session creation and classroom GPS capture"
      backPath="/faculty/sessions"
      backLabel="Back to Sessions"
    />
  ) : (
    <CreateAttendanceSessionInner />
  );
