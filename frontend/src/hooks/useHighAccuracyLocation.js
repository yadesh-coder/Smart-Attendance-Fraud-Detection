import { useState, useRef, useCallback, useEffect } from 'react';
import {
  registerGeoWatch,
  clearGeoWatch,
  registerSensorCleanup,
} from '../utils/mediaCleanup';

const MAX_ACQUISITION_MS = 20000;
const GOOD_ENOUGH_ACCURACY_METERS = 25;
const EXCELLENT_ACCURACY_METERS = 15;
const MAX_ALLOWED_ACCURACY_METERS = 200;
const MAX_AGE_MS = 300000; // 5 min
const MAX_FUTURE_SKEW_MS = 60000; // 1 min

export function classifyLocationQuality(accuracyMeters) {
  if (
    accuracyMeters === null ||
    accuracyMeters === undefined ||
    typeof accuracyMeters !== 'number' ||
    Number.isNaN(accuracyMeters) ||
    !Number.isFinite(accuracyMeters) ||
    accuracyMeters < 0
  ) {
    return 'UNKNOWN';
  }
  if (accuracyMeters <= 30) return 'HIGH';
  if (accuracyMeters <= 75) return 'MODERATE';
  if (accuracyMeters <= MAX_ALLOWED_ACCURACY_METERS) return 'LOW';
  return 'POOR';
}

function isValidCoordReading(pos) {
  if (!pos || !pos.coords) return { ok: false, code: 'INVALID_LOCATION' };
  const { latitude, longitude, accuracy } = pos.coords;
  const ts = typeof pos.timestamp === 'number' && pos.timestamp > 0 ? pos.timestamp : Date.now();

  if (
    latitude === null ||
    latitude === undefined ||
    Number.isNaN(latitude) ||
    !Number.isFinite(latitude) ||
    latitude < -90 ||
    latitude > 90 ||
    longitude === null ||
    longitude === undefined ||
    Number.isNaN(longitude) ||
    !Number.isFinite(longitude) ||
    longitude < -180 ||
    longitude > 180
  ) {
    return { ok: false, code: 'INVALID_LOCATION' };
  }

  if (
    accuracy === null ||
    accuracy === undefined ||
    Number.isNaN(accuracy) ||
    !Number.isFinite(accuracy) ||
    accuracy < 0
  ) {
    return { ok: false, code: 'INVALID_LOCATION' };
  }

  const ageMs = Date.now() - ts;
  if (ageMs > MAX_AGE_MS || ageMs < -MAX_FUTURE_SKEW_MS) {
    return { ok: false, code: 'STALE_LOCATION' };
  }

  return {
    ok: true,
    reading: { latitude, longitude, accuracy, timestamp: ts },
  };
}

function isBetterReading(candidate, currentBest) {
  if (!currentBest) return true;
  // Prefer markedly better accuracy; break ties in favor of fresher reading
  if (candidate.accuracy < currentBest.accuracy - 1) return true;
  if (Math.abs(candidate.accuracy - currentBest.accuracy) <= 1 && candidate.timestamp > currentBest.timestamp) {
    return true;
  }
  return false;
}

/**
 * Reusable high-accuracy geolocation hook using navigator.geolocation.watchPosition.
 * Collects fresh readings up to ~20s, selects the most accurate/recent valid reading
 * (never averages blindly, never fabricates coordinates/accuracy, never selects by classroom proximity),
 * and clears watchers/timers on completion or unmount.
 */
export function useHighAccuracyLocation({
  timeoutMs = MAX_ACQUISITION_MS,
  goodAccuracyMeters = GOOD_ENOUGH_ACCURACY_METERS,
  maxAccuracyMeters = MAX_ALLOWED_ACCURACY_METERS,
} = {}) {
  const [status, setStatus] = useState('IDLE'); // IDLE | ACQUIRING | ACQUIRED | POOR_ACCURACY | ERROR
  const [reading, setReading] = useState(null);
  const [samplesCount, setSamplesCount] = useState(0);
  const [elapsedMs, setElapsedMs] = useState(0);
  const [errorCode, setErrorCode] = useState(null);
  const [errorMessage, setErrorMessage] = useState(null);

  const watchIdRef = useRef(null);
  const timerRef = useRef(null);
  const tickRef = useRef(null);
  const bestRef = useRef(null);
  const countRef = useRef(0);
  const activeRef = useRef(false);
  const generationRef = useRef(0);
  const startedAtRef = useRef(0);
  const lastRejectCodeRef = useRef(null);

  const cleanupWatch = useCallback(() => {
    generationRef.current += 1;
    if (watchIdRef.current !== null) {
      clearGeoWatch(watchIdRef.current);
      watchIdRef.current = null;
    }
    if (timerRef.current !== null) {
      clearTimeout(timerRef.current);
      timerRef.current = null;
    }
    if (tickRef.current !== null) {
      clearInterval(tickRef.current);
      tickRef.current = null;
    }
    activeRef.current = false;
  }, []);

  const finishWithBest = useCallback(
    (onComplete) => {
      const best = bestRef.current;
      cleanupWatch();
      if (!best) {
        const code = lastRejectCodeRef.current || 'TIMEOUT';
        setStatus('ERROR');
        setErrorCode(code);
        setErrorMessage(
          code === 'STALE_LOCATION'
            ? 'Received only stale GPS readings. Enable precise location and try again.'
            : 'Location acquisition timed out. Check your GPS signal and try again.'
        );
        onComplete?.(null, code);
        return;
      }

      setReading(best);
      if (best.accuracy > maxAccuracyMeters) {
        setStatus('POOR_ACCURACY');
        setErrorCode('POOR_ACCURACY');
        setErrorMessage('Your location accuracy is too low. Enable precise location and try again.');
        onComplete?.(best, 'POOR_ACCURACY');
      } else {
        setStatus('ACQUIRED');
        setErrorCode(null);
        setErrorMessage(null);
        onComplete?.(best, null);
      }
    },
    [cleanupWatch, maxAccuracyMeters]
  );

  const start = useCallback(
    (onComplete) => {
      // Prevent duplicate watchers
      cleanupWatch();
      bestRef.current = null;
      countRef.current = 0;
      lastRejectCodeRef.current = null;

      setReading(null);
      setSamplesCount(0);
      setElapsedMs(0);
      setErrorCode(null);
      setErrorMessage(null);

      if (typeof navigator === 'undefined' || !navigator.geolocation) {
        setStatus('ERROR');
        setErrorCode('UNSUPPORTED');
        setErrorMessage('Geolocation is not supported by your browser.');
        onComplete?.(null, 'UNSUPPORTED');
        return;
      }

      activeRef.current = true;
      const myGen = ++generationRef.current;
      startedAtRef.current = Date.now();
      setStatus('ACQUIRING');

      tickRef.current = setInterval(() => {
        if (activeRef.current && generationRef.current === myGen) {
          setElapsedMs(Date.now() - startedAtRef.current);
        }
      }, 250);

      timerRef.current = setTimeout(() => {
        if (activeRef.current && generationRef.current === myGen) {
          finishWithBest(onComplete);
        }
      }, timeoutMs);

      const handleSuccess = (pos) => {
        if (!activeRef.current || generationRef.current !== myGen) return;
        const check = isValidCoordReading(pos);
        if (!check.ok) {
          lastRejectCodeRef.current = check.code;
          return;
        }

        const candidate = check.reading;
        countRef.current += 1;
        setSamplesCount(countRef.current);

        if (isBetterReading(candidate, bestRef.current)) {
          bestRef.current = candidate;
          setReading(candidate);
        }

        // Stop early when reading is sufficiently accurate and stable
        const bestAcc = bestRef.current.accuracy;
        if (
          bestAcc <= EXCELLENT_ACCURACY_METERS ||
          (countRef.current >= 2 && bestAcc <= goodAccuracyMeters)
        ) {
          finishWithBest(onComplete);
        }
      };

      const handleError = (err) => {
        if (!activeRef.current || generationRef.current !== myGen) return;
        // If we already captured a valid reading, finish with it instead of discarding on transient error
        if (bestRef.current && err?.code === err?.TIMEOUT) {
          finishWithBest(onComplete);
          return;
        }
        cleanupWatch();
        setStatus('ERROR');
        if (err?.code === 1) {
          setErrorCode('PERMISSION_DENIED');
          setErrorMessage('Location permission was denied. Allow location access in your browser settings and retry.');
          onComplete?.(null, 'PERMISSION_DENIED');
        } else if (err?.code === 2) {
          setErrorCode('POSITION_UNAVAILABLE');
          setErrorMessage('Location services appear unavailable or disabled. Enable GPS/location services and try again.');
          onComplete?.(null, 'POSITION_UNAVAILABLE');
        } else {
          setErrorCode('TIMEOUT');
          setErrorMessage('Location request timed out. Move near a window or outdoors and try again.');
          onComplete?.(null, 'TIMEOUT');
        }
      };

      const geoOptions = { enableHighAccuracy: true, maximumAge: 0, timeout: timeoutMs };
      if (typeof navigator.geolocation.watchPosition === 'function') {
        const wid = navigator.geolocation.watchPosition(handleSuccess, handleError, geoOptions);
        if (!activeRef.current || generationRef.current !== myGen) {
          clearGeoWatch(wid);
        } else {
          watchIdRef.current = registerGeoWatch(wid);
        }
      } else {
        navigator.geolocation.getCurrentPosition(handleSuccess, handleError, geoOptions);
      }
    },
    [cleanupWatch, finishWithBest, goodAccuracyMeters, timeoutMs]
  );

  const cancel = useCallback(() => {
    cleanupWatch();
    if (bestRef.current) {
      setStatus(bestRef.current.accuracy > maxAccuracyMeters ? 'POOR_ACCURACY' : 'ACQUIRED');
    } else {
      setStatus('IDLE');
    }
  }, [cleanupWatch, maxAccuracyMeters]);

  useEffect(() => {
    const unregister = registerSensorCleanup(cleanupWatch);
    const onHidden = () => {
      if (document.visibilityState === 'hidden') {
        cleanupWatch();
      }
    };
    const onPageHide = () => cleanupWatch();
    document.addEventListener('visibilitychange', onHidden);
    window.addEventListener('pagehide', onPageHide);
    window.addEventListener('beforeunload', onPageHide);
    return () => {
      unregister();
      document.removeEventListener('visibilitychange', onHidden);
      window.removeEventListener('pagehide', onPageHide);
      window.removeEventListener('beforeunload', onPageHide);
      cleanupWatch();
    };
  }, [cleanupWatch]);

  const quality = classifyLocationQuality(reading?.accuracy ?? null);

  return {
    status,
    reading,
    accuracy: reading?.accuracy ?? null,
    quality,
    samplesCount,
    elapsedMs,
    errorCode,
    errorMessage,
    start,
    cancel,
    isAcquiring: status === 'ACQUIRING',
  };
}
