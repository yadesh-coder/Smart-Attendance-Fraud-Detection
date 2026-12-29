import React, { useState, useEffect, useRef, useCallback } from 'react';
import { CloudDemoRestrictionCard, isCloudDemoMode } from '../../components/common/CloudDemoRestrictionCard';
import { useNavigate } from 'react-router-dom';
import { PageHeader } from '../../components/layout/PageHeader';
import { Card } from '../../components/common/Card';
import { Button } from '../../components/common/Button';
import { VerificationStepper } from '../../components/student/VerificationStepper';
import { useVerification } from '../../context/VerificationContext';
import { verificationService } from '../../services/verificationService';
import { Smartphone, RefreshCw, ShieldCheck, AlertCircle, CheckCircle2, ShieldAlert } from 'lucide-react';

const DeviceVerificationPageInner = () => {
  const navigate = useNavigate();
  const { activeSession, stepData, updateStepData } = useVerification();

  const [status, setStatus] = useState('CHECKING');
  const [errorMessage, setErrorMessage] = useState(null);
  const redirectTimerRef = useRef(null);
  const inFlightRef = useRef(false);
  const autoAttemptedKeyRef = useRef(null);

  useEffect(() => {
    return () => {
      if (redirectTimerRef.current) {
        clearTimeout(redirectTimerRef.current);
      }
    };
  }, []);

  useEffect(() => {
    // Sequence Enforcement: Must complete QR, Face, and Location verification first
    if (!stepData.qrVerified) {
      navigate('/student/verification/qr');
    } else if (!stepData.faceVerified) {
      navigate('/student/verification/face');
    } else if (!stepData.locationVerified) {
      navigate('/student/verification/location');
    }
  }, [stepData.qrVerified, stepData.faceVerified, stepData.locationVerified, navigate]);

  const runDeviceVerification = useCallback(async ({ manualRetry = false } = {}) => {
    if (!activeSession || inFlightRef.current) return;
    const targetSessionId = activeSession?.sessionId || stepData.sessionId || activeSession?.id;
    const attemptKey = `${targetSessionId || ''}:${stepData.attemptId || ''}`;
    if (!manualRetry && autoAttemptedKeyRef.current === attemptKey) return;

    inFlightRef.current = true;
    autoAttemptedKeyRef.current = attemptKey;
    setStatus('CHECKING');
    setErrorMessage(null);

    try {
      const result = await verificationService.verifyDevice(null, targetSessionId, stepData.attemptId);

      if (result.status === 'VERIFIED' || result.isRecognized) {
        updateStepData({
          deviceVerified: true,
          deviceStatus: 'VERIFIED',
          rawDeviceStatus: 'DEVICE_RECOGNIZED',
        });

        setStatus('VERIFIED');

        // Transition to Verification Summary step
        if (redirectTimerRef.current) clearTimeout(redirectTimerRef.current);
        redirectTimerRef.current = setTimeout(() => {
          navigate('/student/verification/summary');
        }, 800);
      } else if (result.status === 'SUSPICIOUS') {
        setStatus('SUSPICIOUS');
        setErrorMessage(result.statusMessage || 'Device verification requires review.');
        updateStepData({
          deviceVerified: false,
          deviceStatus: 'SUSPICIOUS',
          rawDeviceStatus: result.rawStatus || 'NEW_DEVICE',
        });
      } else {
        setStatus('FAILED');
        setErrorMessage(result.statusMessage || 'Registered device mismatch detected. Contact your faculty to approve a device reset.');
        updateStepData({
          deviceVerified: false,
          deviceStatus: 'FAILED',
          rawDeviceStatus: result.rawStatus || 'DEVICE_MISMATCH',
        });
      }
    } catch (err) {
      setStatus('FAILED');
      setErrorMessage(err?.message || 'Device verification failed.');
      updateStepData({
        deviceVerified: false,
        deviceStatus: 'FAILED',
        rawDeviceStatus: 'DEVICE_MISMATCH',
      });
    } finally {
      inFlightRef.current = false;
    }
  }, [activeSession, stepData.sessionId, stepData.attemptId, updateStepData, navigate]);

  useEffect(() => {
    if (!activeSession || !stepData.qrVerified || !stepData.faceVerified || !stepData.locationVerified) {
      return;
    }
    if (stepData.deviceVerified) {
      setStatus('VERIFIED');
      if (!redirectTimerRef.current) {
        redirectTimerRef.current = setTimeout(() => {
          navigate('/student/verification/summary');
        }, 300);
      }
      return;
    }
    runDeviceVerification({ manualRetry: false });
  }, [activeSession, stepData.qrVerified, stepData.faceVerified, stepData.locationVerified, stepData.deviceVerified, runDeviceVerification, navigate]);

  if (!activeSession) {
    return (
      <div className="space-y-6 max-w-3xl mx-auto">
        <PageHeader
          title="4. Device Verification"
          subtitle="Checking your registered attendance device."
        />
        <Card>
          <div className="p-8 text-center space-y-4">
            <div className="w-12 h-12 rounded-full bg-amber-50 dark:bg-amber-950/60 border border-amber-200 dark:border-amber-800 text-amber-600 dark:text-amber-400 flex items-center justify-center mx-auto">
              <AlertCircle className="w-6 h-6" />
            </div>
            <div className="space-y-1">
              <h4 className="text-sm font-bold text-slate-900 dark:text-slate-100">
                Your verification session has expired.
              </h4>
              <p className="text-xs text-slate-500 max-w-md mx-auto">
                Attendance session has ended or session state was lost on refresh.
              </p>
            </div>
            <Button
              variant="primary"
              size="sm"
              onClick={() => navigate('/student/live-sessions')}
            >
              Return to Live Sessions
            </Button>
          </div>
        </Card>
      </div>
    );
  }

  return (
    <div className="space-y-6 max-w-3xl mx-auto">
      <PageHeader
        title="4. Device Verification"
        subtitle="Checking your registered attendance device."
      />

      <VerificationStepper
        currentStep="device"
        stepStatuses={{
          qr: stepData.qrStatus,
          face: stepData.faceStatus,
          location: stepData.locationStatus,
          device: stepData.deviceStatus,
        }}
      />

      <Card title="Device Verification">
        <div className="p-6 text-center space-y-6">
          <div className="w-16 h-16 rounded-full bg-[#191F09] border border-[#D4FF00]/25 text-[#D4FF00] flex items-center justify-center mx-auto">
            {status === 'CHECKING' ? (
              <RefreshCw className="w-8 h-8 animate-spin" />
            ) : status === 'VERIFIED' ? (
              <CheckCircle2 className="w-8 h-8 text-emerald-500" />
            ) : status === 'SUSPICIOUS' ? (
              <ShieldAlert className="w-8 h-8 text-amber-500" />
            ) : (
              <Smartphone className="w-8 h-8" />
            )}
          </div>

          <div className="space-y-2 max-w-md mx-auto">
            <h4 className="text-sm font-bold text-slate-900 dark:text-slate-100">
              {status === 'CHECKING'
                ? 'Checking Device Registered...'
                : status === 'VERIFIED'
                ? 'Device Verified'
                : status === 'UNRECOGNIZED'
                ? 'Device Not Recognized'
                : status === 'SUSPICIOUS'
                ? 'Device Verification Requires Review'
                : 'Device Verification Failed'}
            </h4>
            <p className="text-xs text-slate-600 dark:text-slate-400">
              Checking your registered attendance device.
            </p>
          </div>

          {errorMessage && (
            <div className="p-3.5 rounded-xl bg-red-50 dark:bg-red-950/50 border border-red-200 dark:border-red-800 text-red-700 dark:text-red-300 text-xs flex items-center justify-center space-x-2 max-w-md mx-auto">
              <AlertCircle className="w-4 h-4 shrink-0" />
              <span>{errorMessage}</span>
            </div>
          )}

          <div className="pt-2">
            <Button
              variant="primary"
              size="md"
              icon={status === 'CHECKING' ? <RefreshCw className="w-4 h-4 animate-spin" /> : <ShieldCheck className="w-4 h-4" />}
              disabled={status === 'CHECKING'}
              onClick={() => runDeviceVerification({ manualRetry: true })}
            >
              {status === 'CHECKING' ? 'Checking Device...' : 'Try Again'}
            </Button>
          </div>
        </div>
      </Card>
    </div>
  );
};

export const DeviceVerificationPage = () =>
  isCloudDemoMode() ? (
    <CloudDemoRestrictionCard
      title="4. Device Verification"
      subtitle="Registered browser device binding verification."
      feature="Device verification"
      backPath="/student/dashboard"
      backLabel="Back to Dashboard"
    />
  ) : (
    <DeviceVerificationPageInner />
  );
