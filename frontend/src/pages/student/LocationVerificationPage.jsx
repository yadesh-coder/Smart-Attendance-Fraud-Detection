import React, { useState, useEffect, useRef, useCallback } from 'react';
import { CloudDemoRestrictionCard, isCloudDemoMode } from '../../components/common/CloudDemoRestrictionCard';
import { useNavigate } from 'react-router-dom';
import { PageHeader } from '../../components/layout/PageHeader';
import { Card } from '../../components/common/Card';
import { Button } from '../../components/common/Button';
import { VerificationStepper } from '../../components/student/VerificationStepper';
import { useVerification } from '../../context/VerificationContext';
import { verificationService } from '../../services/verificationService';
import { useHighAccuracyLocation } from '../../hooks/useHighAccuracyLocation';
import {
  MapPin,
  Navigation,
  RefreshCw,
  AlertCircle,
  CheckCircle2,
  AlertTriangle,
  WifiOff,
  Clock,
  ShieldAlert,
} from 'lucide-react';

const QUALITY_STYLE = {
  HIGH: 'border-[#4ADE80]/30 bg-[#4ADE80]/10 text-[#4ADE80]',
  MODERATE: 'border-[#D4FF00]/30 bg-[#191F09] text-[#D4FF00]',
  LOW: 'border-[#F59E0B]/30 bg-[#F59E0B]/10 text-[#F59E0B]',
  POOR: 'border-[#F87171]/35 bg-[#F87171]/12 text-[#F87171]',
  UNKNOWN: 'border-[#272A2E] bg-[#14171A] text-[#9CA3AF]',
};

/**
 * 9 distinct states:
 * PERMISSION_DENIED | SERVICES_DISABLED | TIMEOUT | POOR_ACCURACY |
 * STALE_LOCATION | BOUNDARY_UNCERTAIN | OUTSIDE_RADIUS | VERIFIED | SERVICE_UNAVAILABLE
 */
const LocationVerificationPageInner = () => {
  const navigate = useNavigate();
  const { activeSession, stepData, updateStepData } = useVerification();
  const gps = useHighAccuracyLocation({ timeoutMs: 20000, goodAccuracyMeters: 25, maxAccuracyMeters: 200 });

  const [uiState, setUiState] = useState('IDLE');
  const [errorMessage, setErrorMessage] = useState(null);
  const [serverDetails, setServerDetails] = useState(null);

  const submittingRef = useRef(false);
  const navTimerRef = useRef(null);

  useEffect(() => {
    if (!stepData.qrVerified) {
      navigate('/student/verification/qr');
    } else if (!stepData.faceVerified) {
      navigate('/student/verification/face');
    }
  }, [stepData.qrVerified, stepData.faceVerified, navigate]);

  useEffect(() => {
    return () => {
      if (navTimerRef.current) clearTimeout(navTimerRef.current);
      gps.cancel();
    };
  }, []);

  // Automatically cancel GPS acquisition if the session hits its scheduled end time.
  useEffect(() => {
    const endIso = activeSession?.endAt;
    if (!endIso) return undefined;
    const waitMs = new Date(endIso).getTime() - Date.now();
    if (waitMs <= 0) {
      gps.cancel();
      setUiState('SERVICE_UNAVAILABLE');
      setErrorMessage('Attendance session has closed or expired.');
      return undefined;
    }
    if (waitMs > 24 * 60 * 60 * 1000) return undefined;
    const t = setTimeout(() => {
      gps.cancel();
      setUiState('SERVICE_UNAVAILABLE');
      setErrorMessage('Attendance session has closed or expired.');
    }, waitMs);
    return () => clearTimeout(t);
  }, [activeSession?.endAt]);

  const submitReading = useCallback(
    async (reading) => {
      if (submittingRef.current) return;
      const targetSessionId =
        activeSession?.sessionId ||
        activeSession?.attendanceCode ||
        (activeSession?.id ? String(activeSession.id) : '') ||
        stepData.sessionId;

      if (!targetSessionId) {
        setUiState('SERVICE_UNAVAILABLE');
        setErrorMessage('Attendance session location information is unavailable.');
        updateStepData({ locationVerified: false, locationStatus: 'PENDING' });
        return;
      }

      submittingRef.current = true;
      setUiState('VERIFYING_SERVER');
      setErrorMessage(null);

      try {
        const result = await verificationService.verifyGeolocation(
          reading.latitude,
          reading.longitude,
          targetSessionId,
          reading.accuracy,
          reading.timestamp,
          stepData.attemptId
        );

        setServerDetails({
          distanceMeters: result.distanceMeters,
          allowedRadiusMeters: result.allowedRadiusMeters ?? activeSession?.allowedRadiusMeters ?? null,
          accuracyMeters: result.accuracyMeters ?? reading.accuracy,
          locationQuality: result.locationQuality || gps.quality,
        });

        if (result.isWithinRange && result.status === 'VERIFIED') {
          updateStepData({
            locationVerified: true,
            latitude: reading.latitude,
            longitude: reading.longitude,
            locationStatus: 'VERIFIED',
            rawLocationStatus: 'LOCATION_VALID',
          });
          setUiState('VERIFIED');
          navTimerRef.current = setTimeout(() => {
            navigate('/student/verification/device');
          }, 900);
          return;
        }

        // Map distinct backend errorCode / rawStatus cleanly (never mislabel poor accuracy as outside radius!)
        if (result.status === 'SERVICE_UNAVAILABLE' || result.errorCode === 'SERVICE_UNAVAILABLE') {
          setUiState('SERVICE_UNAVAILABLE');
          setErrorMessage(result.statusMessage || 'Location verification service is temporarily unavailable.');
          updateStepData({ locationVerified: false, locationStatus: 'PENDING', rawLocationStatus: 'SERVICE_UNAVAILABLE' });
        } else if (result.errorCode === 'POOR_ACCURACY') {
          setUiState('POOR_ACCURACY');
          setErrorMessage(
            result.statusMessage || 'Your location accuracy is too low. Enable precise location and try again.'
          );
          updateStepData({ locationVerified: false, locationStatus: 'PENDING', rawLocationStatus: 'LOCATION_UNCERTAIN' });
        } else if (result.errorCode === 'BOUNDARY_UNCERTAIN') {
          setUiState('BOUNDARY_UNCERTAIN');
          setErrorMessage(
            result.statusMessage || 'Your position is near the attendance boundary with low GPS precision. Please retry.'
          );
          updateStepData({ locationVerified: false, locationStatus: 'PENDING', rawLocationStatus: 'LOCATION_UNCERTAIN' });
        } else if (result.rawStatus === 'LOCATION_STALE' || result.errorCode === 'STALE_LOCATION' || result.errorCode === 'FUTURE_TIMESTAMP') {
          setUiState('STALE_LOCATION');
          setErrorMessage(result.statusMessage || 'Your GPS timestamp is stale. Acquire a fresh location and try again.');
          updateStepData({ locationVerified: false, locationStatus: 'PENDING', rawLocationStatus: 'LOCATION_STALE' });
        } else if (result.rawStatus === 'LOCATION_OUTSIDE_RADIUS' || result.errorCode === 'OUTSIDE_RADIUS') {
          setUiState('OUTSIDE_RADIUS');
          setErrorMessage(result.statusMessage || 'Your current location is outside the allowed attendance radius.');
          updateStepData({ locationVerified: false, locationStatus: 'FAILED', rawLocationStatus: 'LOCATION_OUTSIDE_RADIUS' });
        } else {
          setUiState('SERVICE_UNAVAILABLE');
          setErrorMessage(result.statusMessage || 'Unable to verify your location. Please retry.');
          updateStepData({ locationVerified: false, locationStatus: 'PENDING', rawLocationStatus: result.rawStatus || 'LOCATION_INVALID' });
        }
      } catch (err) {
        setUiState('SERVICE_UNAVAILABLE');
        setErrorMessage(err?.response?.data?.message || err?.message || 'Location verification service is unavailable.');
        updateStepData({ locationVerified: false, locationStatus: 'PENDING' });
      } finally {
        submittingRef.current = false;
      }
    },
    [activeSession, stepData.attemptId, stepData.sessionId, updateStepData, navigate, gps.quality]
  );

  const startAcquisition = useCallback(() => {
    if (submittingRef.current || gps.isAcquiring) return;
    setErrorMessage(null);
    setServerDetails(null);
    setUiState('ACQUIRING');

    gps.start((reading, errCode) => {
      if (errCode === 'PERMISSION_DENIED') {
        setUiState('PERMISSION_DENIED');
        setErrorMessage('Location permission was denied. Allow precise location access in your browser settings and retry.');
        updateStepData({ locationVerified: false, locationStatus: 'PENDING' });
        return;
      }
      if (errCode === 'POSITION_UNAVAILABLE' || errCode === 'UNSUPPORTED') {
        setUiState('SERVICES_DISABLED');
        setErrorMessage('Location services appear disabled or unavailable. Enable GPS/location services and try again.');
        updateStepData({ locationVerified: false, locationStatus: 'PENDING' });
        return;
      }
      if (errCode === 'TIMEOUT') {
        setUiState('TIMEOUT');
        setErrorMessage('Location acquisition timed out. Move near a window or outdoors and try again.');
        updateStepData({ locationVerified: false, locationStatus: 'PENDING' });
        return;
      }
      if (errCode === 'STALE_LOCATION') {
        setUiState('STALE_LOCATION');
        setErrorMessage('Received only stale GPS readings. Enable precise location and try again.');
        updateStepData({ locationVerified: false, locationStatus: 'PENDING' });
        return;
      }
      if (errCode === 'POOR_ACCURACY' || (reading && reading.accuracy > 200)) {
        setUiState('POOR_ACCURACY');
        setErrorMessage('Your location accuracy is too low. Enable precise location and try again.');
        updateStepData({ locationVerified: false, locationStatus: 'PENDING', rawLocationStatus: 'LOCATION_UNCERTAIN' });
        return;
      }
      if (reading) {
        submitReading(reading);
      }
    });
  }, [gps, submitReading, updateStepData]);

  useEffect(() => {
    if (stepData.qrVerified && stepData.faceVerified) {
      startAcquisition();
    }
  }, [stepData.qrVerified, stepData.faceVerified]);

  if (!activeSession) {
    return (
      <div className="space-y-6 max-w-3xl mx-auto">
        <PageHeader
          title="3. Location Verification"
          subtitle="Verify that your current position is within the permitted attendance area."
        />
        <Card>
          <div className="p-8 text-center space-y-4">
            <div className="w-12 h-12 rounded-full bg-[#F59E0B]/12 border border-[#F59E0B]/30 text-[#F59E0B] flex items-center justify-center mx-auto">
              <AlertCircle className="w-6 h-6" />
            </div>
            <div className="space-y-1">
              <h4 className="text-sm font-bold text-[#F5F5F5]">
                Your verification session has expired.
              </h4>
              <p className="text-xs text-[#9CA3AF] max-w-md mx-auto">
                Attendance session has ended or session state was lost on refresh.
              </p>
            </div>
            <Button variant="primary" size="sm" onClick={() => navigate('/student/live-sessions')}>
              Return to Live Sessions
            </Button>
          </div>
        </Card>
      </div>
    );
  }

  const isBusy = uiState === 'ACQUIRING' || uiState === 'VERIFYING_SERVER';
  const displayedRadius = serverDetails?.allowedRadiusMeters ?? activeSession?.allowedRadiusMeters ?? null;
  const displayedAccuracy = serverDetails?.accuracyMeters ?? gps.accuracy;
  const displayedQuality = serverDetails?.locationQuality ?? gps.quality;
  const elapsedSec = (gps.elapsedMs / 1000).toFixed(1);

  const STATE_META = {
    IDLE: { title: 'Location Permission Required', icon: MapPin, tone: 'text-[#D4FF00]', box: 'bg-[#191F09] border-[#D4FF00]/25' },
    ACQUIRING: { title: 'Acquiring precise location...', icon: RefreshCw, tone: 'text-[#D4FF00] animate-spin', box: 'bg-[#191F09] border-[#D4FF00]/25' },
    VERIFYING_SERVER: { title: 'Verifying distance with server...', icon: RefreshCw, tone: 'text-[#D4FF00] animate-spin', box: 'bg-[#191F09] border-[#D4FF00]/25' },
    VERIFIED: { title: 'Location Verified', icon: CheckCircle2, tone: 'text-[#4ADE80]', box: 'bg-[#4ADE80]/12 border-[#4ADE80]/30' },
    PERMISSION_DENIED: { title: 'Location Permission Denied', icon: ShieldAlert, tone: 'text-[#F59E0B]', box: 'bg-[#F59E0B]/12 border-[#F59E0B]/30' },
    SERVICES_DISABLED: { title: 'Location Services Unavailable', icon: WifiOff, tone: 'text-[#F59E0B]', box: 'bg-[#F59E0B]/12 border-[#F59E0B]/30' },
    TIMEOUT: { title: 'Location Acquisition Timed Out', icon: Clock, tone: 'text-[#F59E0B]', box: 'bg-[#F59E0B]/12 border-[#F59E0B]/30' },
    POOR_ACCURACY: { title: 'Location Accuracy Too Low', icon: AlertTriangle, tone: 'text-[#F59E0B]', box: 'bg-[#F59E0B]/12 border-[#F59E0B]/30' },
    STALE_LOCATION: { title: 'Stale Location Reading', icon: Clock, tone: 'text-[#F59E0B]', box: 'bg-[#F59E0B]/12 border-[#F59E0B]/30' },
    BOUNDARY_UNCERTAIN: { title: 'Uncertain Boundary Location', icon: AlertTriangle, tone: 'text-[#F59E0B]', box: 'bg-[#F59E0B]/12 border-[#F59E0B]/30' },
    OUTSIDE_RADIUS: { title: 'Outside Attendance Radius', icon: AlertCircle, tone: 'text-[#F87171]', box: 'bg-[#F87171]/12 border-[#F87171]/35' },
    SERVICE_UNAVAILABLE: { title: 'Verification Service Unavailable', icon: WifiOff, tone: 'text-[#F87171]', box: 'bg-[#F87171]/12 border-[#F87171]/35' },
  };

  const meta = STATE_META[uiState] || STATE_META.IDLE;
  const Icon = meta.icon;

  return (
    <div className="space-y-6 max-w-3xl mx-auto">
      <PageHeader
        title="3. Location Verification"
        subtitle="Using high-accuracy GPS to confirm you are within the permitted classroom area."
      />

      <VerificationStepper
        currentStep="location"
        stepStatuses={{
          qr: stepData.qrStatus,
          face: stepData.faceStatus,
          location: stepData.locationStatus,
        }}
      />

      <Card title="Location Verification">
        <div className="p-6 text-center space-y-5">
          <div className={`w-16 h-16 rounded-full border flex items-center justify-center mx-auto ${meta.box}`}>
            <Icon className={`w-8 h-8 ${meta.tone}`} />
          </div>

          <div className="space-y-1.5 max-w-md mx-auto">
            <h4 className="font-display text-base font-bold text-[#F5F5F5]">{meta.title}</h4>
            <p className="text-xs text-[#A1A1AA]">
              {uiState === 'ACQUIRING'
                ? `Collecting fresh GPS readings (${elapsedSec}s · ${gps.samplesCount} received)...`
                : uiState === 'VERIFIED'
                ? 'Proceeding to device verification...'
                : 'Make sure precise location is enabled in your browser and device settings.'}
            </p>
          </div>

          {/* Live Location Metrics (no raw lat/lon exposed in UI) */}
          <div className="grid grid-cols-2 sm:grid-cols-4 gap-3 max-w-xl mx-auto text-left">
            <div className="rounded-xl bg-[#0E1113] border border-[#232629] p-3">
              <p className="text-[10px] uppercase tracking-wider text-[#9CA3AF]">Accuracy</p>
              <p className="font-display text-base font-bold text-[#F5F5F5] tabular-nums mt-0.5">
                {displayedAccuracy !== null && displayedAccuracy !== undefined
                  ? `±${Math.round(displayedAccuracy)}m`
                  : '—'}
              </p>
            </div>
            <div className="rounded-xl bg-[#0E1113] border border-[#232629] p-3">
              <p className="text-[10px] uppercase tracking-wider text-[#9CA3AF]">Quality</p>
              <span
                className={`inline-block mt-1 px-2 py-0.5 rounded border text-[10px] font-semibold uppercase ${
                  QUALITY_STYLE[displayedQuality] || QUALITY_STYLE.UNKNOWN
                }`}
              >
                {displayedQuality || 'UNKNOWN'}
              </span>
            </div>
            <div className="rounded-xl bg-[#0E1113] border border-[#232629] p-3">
              <p className="text-[10px] uppercase tracking-wider text-[#9CA3AF]">Allowed Radius</p>
              <p className="font-display text-base font-bold text-[#F5F5F5] tabular-nums mt-0.5">
                {displayedRadius !== null ? `${Math.round(displayedRadius)}m` : '—'}
              </p>
            </div>
            <div className="rounded-xl bg-[#0E1113] border border-[#232629] p-3">
              <p className="text-[10px] uppercase tracking-wider text-[#9CA3AF]">Distance</p>
              <p className="font-display text-base font-bold text-[#F5F5F5] tabular-nums mt-0.5">
                {serverDetails?.distanceMeters !== null && serverDetails?.distanceMeters !== undefined
                  ? `${Math.round(serverDetails.distanceMeters)}m`
                  : '—'}
              </p>
            </div>
          </div>

          {errorMessage && (
            <div
              className={`p-3.5 rounded-xl border text-xs flex items-center justify-center gap-2 max-w-md mx-auto ${
                uiState === 'OUTSIDE_RADIUS' || uiState === 'SERVICE_UNAVAILABLE'
                  ? 'bg-[#F87171]/10 border-[#F87171]/35 text-[#F87171]'
                  : 'bg-[#F59E0B]/10 border-[#F59E0B]/35 text-[#FCD34D]'
              }`}
            >
              <AlertCircle className="w-4 h-4 shrink-0" />
              <span>{errorMessage}</span>
            </div>
          )}

          {uiState !== 'VERIFIED' && (
            <div className="pt-1 flex justify-center">
              <Button
                variant="primary"
                size="md"
                icon={
                  isBusy ? (
                    <RefreshCw className="w-4 h-4 animate-spin" />
                  ) : (
                    <Navigation className="w-4 h-4" />
                  )
                }
                disabled={isBusy}
                onClick={startAcquisition}
              >
                {isBusy ? 'Acquiring precise location...' : 'Retry Location'}
              </Button>
            </div>
          )}
        </div>
      </Card>
    </div>
  );
};

export const LocationVerificationPage = () =>
  isCloudDemoMode() ? (
    <CloudDemoRestrictionCard
      title="3. Location Verification"
      subtitle="Browser GPS geofencing check."
      feature="GPS location verification"
      backPath="/student/dashboard"
      backLabel="Back to Dashboard"
    />
  ) : (
    <LocationVerificationPageInner />
  );
