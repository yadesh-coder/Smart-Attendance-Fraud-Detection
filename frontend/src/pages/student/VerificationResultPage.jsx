import React, { useEffect } from 'react';
import { useNavigate } from 'react-router-dom';
import { PageHeader } from '../../components/layout/PageHeader';
import { VerificationStepper } from '../../components/student/VerificationStepper';
import { AttendanceResultCard } from '../../components/student/AttendanceResultCard';
import { useVerification } from '../../context/VerificationContext';
import { releaseAllActiveSensors } from '../../utils/mediaCleanup';

export const VerificationResultPage = () => {
  const navigate = useNavigate();
  const { stepData } = useVerification();
  const decision = stepData.finalDecision;

  // Guarantee all camera streams and GPS watchers are released when final result is displayed.
  useEffect(() => {
    releaseAllActiveSensors();
  }, []);

  // Determine failed step if any
  const getFailedStepName = () => {
    if (decision?.failedStep) return decision.failedStep;
    if (stepData.qrStatus === 'FAILED') return 'QR Verification';
    if (stepData.faceStatus === 'FAILED') return 'Face Verification';
    if (stepData.locationStatus === 'FAILED') return 'Location Verification';
    if (stepData.deviceStatus === 'FAILED') return 'Device Verification';
    return null;
  };

  const fraudStatus = decision?.fraudStatus || decision?.status || stepData.fraudStatus || 'FAILED';
  const attendanceStatus = decision?.finalAttendanceStatus || decision?.attendanceStatus || (fraudStatus === 'SAFE' ? 'PRESENT' : fraudStatus === 'SUSPICIOUS' ? 'SUSPICIOUS' : fraudStatus === 'PENDING' ? 'PENDING' : 'REJECTED');

  const resultData = {
    attendanceStatus: attendanceStatus,
    fraudStatus: fraudStatus,
    riskLevel: decision?.riskLevel ?? stepData.riskLevel ?? null,
    riskScore: decision?.riskScore ?? stepData.riskScore ?? null,
    message: decision?.message || (fraudStatus === 'SAFE' ? 'Your attendance has been successfully recorded.' : fraudStatus === 'SUSPICIOUS' ? 'Attendance requires review by faculty.' : 'Attendance verification failed.'),
    failedStep: getFailedStepName(),
    rawQrStatus: decision?.rawQrStatus || stepData.rawQrStatus || 'NOT_AVAILABLE',
    rawFaceStatus: decision?.rawFaceStatus || stepData.rawFaceStatus || 'NOT_AVAILABLE',
    rawDeviceStatus: decision?.rawDeviceStatus || stepData.rawDeviceStatus || 'NOT_AVAILABLE',
    rawLocationStatus: decision?.rawLocationStatus || stepData.rawLocationStatus || 'NOT_AVAILABLE',
    mlAnomalyScore: decision?.mlAnomalyScore ?? stepData.mlAnomalyScore ?? null,
    mlAnomalyLabel: decision?.mlAnomalyLabel ?? stepData.mlAnomalyLabel ?? null,
    verificationSummary: decision?.verificationSummary || {
      qrStatus: stepData.qrStatus,
      faceStatus: stepData.faceStatus,
      locationStatus: stepData.locationStatus,
      deviceStatus: stepData.deviceStatus,
    },
  };

  return (
    <div className="space-y-6 max-w-3xl mx-auto">
      <PageHeader
        title="Attendance Verification Result"
        subtitle="Final verification outcome provided by backend security analysis."
      />

      <VerificationStepper
        currentStep="result"
        stepStatuses={{
          qr: stepData.qrStatus,
          face: stepData.faceStatus,
          location: stepData.locationStatus,
          device: stepData.deviceStatus,
          result: fraudStatus,
        }}
      />

      <AttendanceResultCard
        data={resultData}
        onRetry={() => navigate('/student/verification/qr')}
        onReturnToLiveSessions={() => navigate('/student/live-sessions')}
      />
    </div>
  );
};
