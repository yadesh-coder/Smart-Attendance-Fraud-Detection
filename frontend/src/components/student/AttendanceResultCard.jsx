import React from 'react';
import { useNavigate } from 'react-router-dom';
import { Card } from '../common/Card';
import { Button } from '../common/Button';
import { FraudStatusBadge } from '../common/FraudStatusBadge';
import { RiskBadge } from '../common/RiskBadge';
import { CheckCircle2, ShieldAlert, XCircle, ArrowRight, RefreshCw, QrCode, Camera, MapPin, Smartphone, Cpu } from 'lucide-react';

export const AttendanceResultCard = ({
  data,
  onRetry,
  onReturnToLiveSessions,
}) => {
  const navigate = useNavigate();

  const fraudStatus = (data?.fraudStatus || 'FAILED').toUpperCase();
  const attendanceStatus = (data?.attendanceStatus || 'NOT_MARKED').toUpperCase();
  const riskLevel = data?.riskLevel;
  const failedStep = data?.failedStep;

  const rawQr = data?.rawQrStatus || 'NOT_AVAILABLE';
  const rawFace = data?.rawFaceStatus || 'NOT_AVAILABLE';
  const rawDevice = data?.rawDeviceStatus || 'NOT_AVAILABLE';
  const rawLocation = data?.rawLocationStatus || 'NOT_AVAILABLE';
  const mlScore = data?.mlAnomalyScore;
  const mlLabel = data?.mlAnomalyLabel || null;

  const isSuccess = attendanceStatus === 'PRESENT' || (fraudStatus === 'SAFE' && attendanceStatus === 'ALREADY_MARKED');
  const isPendingOrReview = [
    'SUSPICIOUS',
    'PENDING',
    'PENDING_REVIEW',
    'LOCATION_UNCERTAIN',
    'ALREADY_MARKED',
    'VERIFICATION_UNAVAILABLE',
  ].includes(attendanceStatus) || fraudStatus === 'SUSPICIOUS' || fraudStatus === 'PENDING';

  const headingText = (() => {
    switch (attendanceStatus) {
      case 'PRESENT': return 'Attendance Verified';
      case 'ALREADY_MARKED': return 'Attendance Already Recorded';
      case 'ABSENT': return 'Marked Absent';
      case 'SUSPICIOUS':
      case 'PENDING_REVIEW': return 'Attendance Marked Suspicious';
      case 'PENDING': return 'Attendance Verification Pending';
      case 'LOCATION_UNCERTAIN': return 'Location Verification Uncertain';
      case 'DEVICE_MISMATCH': return 'Device Mismatch Detected';
      case 'FACE_MISMATCH': return 'Face Verification Failed';
      case 'SESSION_EXPIRED': return 'Attendance Session Expired';
      case 'VERIFICATION_UNAVAILABLE': return 'Verification Temporarily Unavailable';
      case 'BIOMETRIC_TEMPLATE_ERROR': return 'Biometric Template Error';
      default:
        return fraudStatus === 'SUSPICIOUS'
          ? 'Attendance Marked Suspicious'
          : fraudStatus === 'PENDING'
          ? 'Attendance Verification Pending'
          : 'Attendance Verification Rejected';
    }
  })();

  const signalColor = (val) => {
    const u = String(val || '').toUpperCase();
    if (['QR_VALID', 'FACE_MATCH', 'LOCATION_VALID', 'DEVICE_RECOGNIZED', 'DEVICE_VALID', 'VERIFIED'].includes(u)) {
      return 'text-[#4ADE80]';
    }
    if (['NOT_AVAILABLE', 'SERVICE_UNAVAILABLE', 'VERIFICATION_UNAVAILABLE', 'LOCATION_UNCERTAIN', 'NEW_DEVICE', 'PENDING'].includes(u)) {
      return 'text-[#F59E0B]';
    }
    return 'text-[#F87171]';
  };

  return (
    <Card>
      <div className="p-6 space-y-6 text-center">
        {/* Main Status Icon & Header */}
        {isSuccess ? (
          <div className="w-16 h-16 rounded-full bg-emerald-50 dark:bg-emerald-950/60 border border-emerald-200 dark:border-emerald-800 text-emerald-600 dark:text-emerald-400 flex items-center justify-center mx-auto">
            <CheckCircle2 className="w-8 h-8" />
          </div>
        ) : isPendingOrReview ? (
          <div className="w-16 h-16 rounded-full bg-amber-50 dark:bg-amber-950/60 border border-amber-200 dark:border-amber-800 text-amber-600 dark:text-amber-400 flex items-center justify-center mx-auto">
            <ShieldAlert className="w-8 h-8" />
          </div>
        ) : (
          <div className="w-16 h-16 rounded-full bg-red-50 dark:bg-red-950/60 border border-red-200 dark:border-red-800 text-red-600 dark:text-red-400 flex items-center justify-center mx-auto">
            <XCircle className="w-8 h-8" />
          </div>
        )}

        <div className="space-y-2">
          <h3 className="text-lg font-bold text-slate-900 dark:text-slate-100">
            {headingText}
          </h3>

          <div className="flex flex-wrap items-center justify-center gap-2">
            <span className={`px-3 py-1 rounded-full text-xs font-bold uppercase ${
              isSuccess
                ? 'bg-emerald-100 dark:bg-emerald-950 border border-emerald-200 text-emerald-800 dark:text-emerald-300'
                : isPendingOrReview
                ? 'bg-amber-100 dark:bg-amber-950 border border-amber-200 text-amber-800 dark:text-amber-300'
                : 'bg-red-100 dark:bg-red-950 border border-red-200 text-red-800 dark:text-red-300'
            }`}>
              {attendanceStatus.replace(/_/g, ' ')}
            </span>
            <FraudStatusBadge status={fraudStatus} />
            <RiskBadge riskLevel={riskLevel} />
          </div>

          <p className="text-xs text-slate-600 dark:text-slate-400 pt-1 max-w-md mx-auto">
            {data?.message || 'Multi-signal verification processed.'}
          </p>
        </div>

        {/* Detailed Breakdown Grid */}
        <div className="p-4 rounded-xl border border-slate-200 dark:border-slate-800 bg-slate-50 dark:bg-slate-800/40 text-xs text-left space-y-3 max-w-lg mx-auto">
          <h4 className="font-bold text-slate-800 dark:text-slate-200 uppercase tracking-wider text-[11px]">
            Security Signal Breakdown
          </h4>

          <div className="grid grid-cols-1 sm:grid-cols-2 gap-2">
            <div className="p-2.5 rounded-lg bg-white dark:bg-slate-900 border border-slate-200 dark:border-slate-800 flex items-center justify-between gap-2">
              <span className="flex items-center gap-1.5 font-medium text-slate-600 dark:text-slate-400 shrink-0">
                <QrCode className="w-3.5 h-3.5 text-[#D4FF00]" /> QR Code
              </span>
              <span className={`font-bold text-right break-words ${signalColor(rawQr)}`}>{rawQr}</span>
            </div>

            <div className="p-2.5 rounded-lg bg-white dark:bg-slate-900 border border-slate-200 dark:border-slate-800 flex items-center justify-between gap-2">
              <span className="flex items-center gap-1.5 font-medium text-slate-600 dark:text-slate-400 shrink-0">
                <Camera className="w-3.5 h-3.5 text-emerald-500" /> Face
              </span>
              <span className={`font-bold text-right break-words ${signalColor(rawFace)}`}>{rawFace}</span>
            </div>

            <div className="p-2.5 rounded-lg bg-white dark:bg-slate-900 border border-slate-200 dark:border-slate-800 flex items-center justify-between gap-2">
              <span className="flex items-center gap-1.5 font-medium text-slate-600 dark:text-slate-400 shrink-0">
                <MapPin className="w-3.5 h-3.5 text-amber-500" /> Location
              </span>
              <span className={`font-bold text-right break-words ${signalColor(rawLocation)}`}>{rawLocation}</span>
            </div>

            <div className="p-2.5 rounded-lg bg-white dark:bg-slate-900 border border-slate-200 dark:border-slate-800 flex items-center justify-between gap-2">
              <span className="flex items-center gap-1.5 font-medium text-slate-600 dark:text-slate-400 shrink-0">
                <Smartphone className="w-3.5 h-3.5 text-[#D4FF00]" /> Device
              </span>
              <span className={`font-bold text-right break-words ${signalColor(rawDevice)}`}>{rawDevice}</span>
            </div>
          </div>

          <div className="pt-2 border-t border-slate-200 dark:border-slate-700/60 grid grid-cols-1 sm:grid-cols-2 gap-2">
            <div className="p-2.5 rounded-lg bg-white dark:bg-slate-900 border border-slate-200 dark:border-slate-800 flex items-center justify-between gap-2">
              <span className="font-medium text-slate-600 dark:text-slate-400">Decision</span>
              <span className="font-bold text-slate-900 dark:text-slate-100">{fraudStatus}</span>
            </div>

            <div className="p-2.5 rounded-lg bg-white dark:bg-slate-900 border border-slate-200 dark:border-slate-800 flex items-center justify-between gap-2">
              <span className="flex items-center gap-1 font-medium text-slate-600 dark:text-slate-400 shrink-0">
                <Cpu className="w-3.5 h-3.5 text-[#D4FF00]" /> ML IsolationForest
              </span>
              <span className="font-mono font-bold text-[#D4FF00] text-right">
                {typeof mlScore === 'number'
                  ? `${mlScore.toFixed(4)}${mlLabel ? ` (${mlLabel})` : ''}`
                  : mlLabel || 'Unavailable'}
              </span>
            </div>
          </div>
        </div>

        {/* Action Buttons */}
        <div className="pt-2 flex flex-wrap items-center justify-center gap-3">
          {fraudStatus !== 'SAFE' && onRetry && (
            <Button
              variant="primary"
              size="md"
              icon={<RefreshCw className="w-4 h-4" />}
              onClick={onRetry}
            >
              Try Again
            </Button>
          )}

          <Button
            variant={fraudStatus === 'SAFE' ? 'primary' : 'outline'}
            size="md"
            icon={<ArrowRight className="w-4 h-4" />}
            onClick={onReturnToLiveSessions || (() => navigate('/student/attendance'))}
          >
            {fraudStatus === 'SAFE' ? 'View Attendance Records' : 'Return to Live Sessions'}
          </Button>
        </div>
      </div>
    </Card>
  );
};
