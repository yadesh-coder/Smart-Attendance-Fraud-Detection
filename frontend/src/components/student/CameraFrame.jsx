import React, { useState, useEffect, useRef, useCallback } from 'react';
import jsQR from 'jsqr';
import { Button } from '../common/Button';
import {
  registerMediaStream,
  stopMediaStream,
  registerSensorCleanup,
} from '../../utils/mediaCleanup';
import { Camera, AlertCircle, RefreshCw, CheckCircle2, QrCode, XCircle } from 'lucide-react';

function extractQrToken(rawValue) {
  const trimmed = String(rawValue || '').trim();
  if (!trimmed) return '';
  if (trimmed.startsWith('{') && trimmed.endsWith('}')) {
    try {
      const parsed = JSON.parse(trimmed);
      if (parsed && typeof parsed.qrToken === 'string' && parsed.qrToken.trim()) {
        return parsed.qrToken.trim();
      }
      if (parsed && typeof parsed.token === 'string' && parsed.token.trim()) {
        return parsed.token.trim();
      }
    } catch {
      // Not JSON; fall through and return exact raw scanned string.
    }
  }
  return trimmed;
}

export const CameraFrame = ({
  mode,
  instructions,
  onCaptureOrScan,
  onCancel,
  statusText,
  isProcessing = false,
  disabled = false,
}) => {
  const [hasPermission, setHasPermission] = useState(null);
  const [stoppedReason, setStoppedReason] = useState(null); // 'CAPTURED' | 'BACKGROUND' | 'CANCELLED' | null
  const [manualInput, setManualInput] = useState('');
  const [showManualInput, setShowManualInput] = useState(false);
  const [scanHint, setScanHint] = useState('');

  const videoRef = useRef(null);
  const streamRef = useRef(null);
  const canvasRef = useRef(null);
  const detectorRef = useRef(null);
  const scanIntervalRef = useRef(null);
  const generationRef = useRef(0);
  const mountedRef = useRef(true);
  const lastDecodedRef = useRef({ value: '', at: 0 });
  const isProcessingRef = useRef(isProcessing);
  isProcessingRef.current = isProcessing;
  const onCaptureRef = useRef(onCaptureOrScan);
  onCaptureRef.current = onCaptureOrScan;

  const stopCamera = useCallback((reason = null) => {
    // Bump generation so any in-flight getUserMedia() promise discards its stream immediately.
    generationRef.current += 1;

    if (scanIntervalRef.current) {
      clearInterval(scanIntervalRef.current);
      scanIntervalRef.current = null;
    }

    if (streamRef.current || videoRef.current) {
      stopMediaStream(streamRef.current, videoRef.current);
      streamRef.current = null;
    }

    if (canvasRef.current) {
      canvasRef.current.width = 0;
      canvasRef.current.height = 0;
      canvasRef.current = null;
    }

    detectorRef.current = null;

    if (reason && mountedRef.current) {
      setStoppedReason(reason);
    }
  }, []);

  const startCamera = useCallback(async () => {
    if (disabled || import.meta.env?.VITE_BACKEND_MODE === 'cloud_demo') {
      setHasPermission(false);
      return;
    }
    // Always stop any previous stream cleanly before starting a new one.
    stopCamera(null);
    const myGen = ++generationRef.current;

    if (mountedRef.current) {
      setStoppedReason(null);
      setHasPermission(null);
      setScanHint('');
    }

    try {
      if (!navigator.mediaDevices || !navigator.mediaDevices.getUserMedia) {
        if (mountedRef.current && generationRef.current === myGen) {
          setHasPermission(false);
        }
        return;
      }
      const videoConstraints =
        mode === 'face'
          ? { facingMode: 'user', width: { ideal: 640 }, height: { ideal: 480 } }
          : { facingMode: { ideal: 'environment' }, width: { ideal: 1280 }, height: { ideal: 720 } };

      const stream = await navigator.mediaDevices.getUserMedia({ video: videoConstraints });

      // Late async callback guard: stop stream immediately if cancelled, unmounted, or hidden.
      if (
        !mountedRef.current ||
        generationRef.current !== myGen ||
        (typeof document !== 'undefined' && document.visibilityState === 'hidden')
      ) {
        stopMediaStream(stream);
        return;
      }

      registerMediaStream(stream);
      streamRef.current = stream;
      setHasPermission(true);
    } catch {
      if (mountedRef.current && generationRef.current === myGen) {
        setHasPermission(false);
      }
    }
  }, [disabled, mode, stopCamera]);

  // Mount/mode lifecycle + global logout/hide/close sensor release.
  useEffect(() => {
    mountedRef.current = true;
    const unregister = registerSensorCleanup(() => stopCamera('CANCELLED'));

    const handleVisibility = () => {
      if (document.visibilityState === 'hidden') {
        // Release immediately on hide; do NOT auto-restart on return.
        stopCamera('BACKGROUND');
      }
    };
    const handlePageHide = () => {
      stopCamera('BACKGROUND');
    };
    document.addEventListener('visibilitychange', handleVisibility);
    window.addEventListener('pagehide', handlePageHide);
    window.addEventListener('beforeunload', handlePageHide);

    if (disabled || import.meta.env?.VITE_BACKEND_MODE === 'cloud_demo') {
      setHasPermission(false);
    } else {
      startCamera();
    }

    return () => {
      mountedRef.current = false;
      unregister();
      document.removeEventListener('visibilitychange', handleVisibility);
      window.removeEventListener('pagehide', handlePageHide);
      window.removeEventListener('beforeunload', handlePageHide);
      stopCamera(null);
    };
  }, [mode, disabled, startCamera, stopCamera]);

  // Stop camera immediately if parent disables it (e.g., session expired or verification done).
  useEffect(() => {
    if (disabled) {
      stopCamera('CANCELLED');
    }
  }, [disabled, stopCamera]);

  // Stop camera when switching to manual QR token input.
  useEffect(() => {
    if (showManualInput) {
      stopCamera('CANCELLED');
    }
  }, [showManualInput, stopCamera]);

  useEffect(() => {
    if (hasPermission === true && !stoppedReason && !showManualInput && videoRef.current && streamRef.current) {
      videoRef.current.srcObject = streamRef.current;
      videoRef.current.play().catch(() => {});
    }
  }, [hasPermission, stoppedReason, showManualInput]);

  const decodeCurrentQrFrame = useCallback(async () => {
    const video = videoRef.current;
    if (!video || video.readyState < 2 || video.videoWidth <= 0 || video.videoHeight <= 0) {
      return null;
    }

    if (typeof window !== 'undefined' && 'BarcodeDetector' in window) {
      try {
        if (!detectorRef.current) {
          detectorRef.current = new window.BarcodeDetector({ formats: ['qr_code'] });
        }
        const codes = await detectorRef.current.detect(video);
        if (codes && codes.length > 0 && codes[0].rawValue) {
          return extractQrToken(codes[0].rawValue);
        }
      } catch {
        // Fall through to pure-JS jsQR decoder if native detector fails on this device.
      }
    }

    if (!canvasRef.current) {
      canvasRef.current = document.createElement('canvas');
    }
    const canvas = canvasRef.current;
    const vw = video.videoWidth;
    const vh = video.videoHeight;
    const maxDim = 960;
    const scale = Math.min(1, maxDim / Math.max(vw, vh));
    canvas.width = Math.max(1, Math.round(vw * scale));
    canvas.height = Math.max(1, Math.round(vh * scale));
    const ctx = canvas.getContext('2d', { willReadFrequently: true });
    if (!ctx) return null;
    ctx.drawImage(video, 0, 0, canvas.width, canvas.height);
    const imageData = ctx.getImageData(0, 0, canvas.width, canvas.height);
    const decoded = jsQR(imageData.data, imageData.width, imageData.height, {
      inversionAttempts: 'attemptBoth',
    });
    if (decoded && decoded.data) {
      return extractQrToken(decoded.data);
    }
    return null;
  }, []);

  // Automatic real-time QR scanning loop when in QR mode.
  useEffect(() => {
    if (mode !== 'qr' || hasPermission !== true || stoppedReason || showManualInput || disabled) {
      return undefined;
    }
    let cancelled = false;
    let scanning = false;
    const myGen = generationRef.current;

    scanIntervalRef.current = setInterval(async () => {
      if (cancelled || scanning || isProcessingRef.current || generationRef.current !== myGen) return;
      scanning = true;
      try {
        const token = await decodeCurrentQrFrame();
        if (cancelled || !token || isProcessingRef.current || generationRef.current !== myGen) return;
        const now = Date.now();
        if (lastDecodedRef.current.value === token && now - lastDecodedRef.current.at < 3000) {
          return;
        }
        lastDecodedRef.current = { value: token, at: now };
        setScanHint('');
        // Stop rear camera immediately upon successful QR decode!
        stopCamera('CAPTURED');
        if (onCaptureRef.current) {
          onCaptureRef.current(token);
        }
      } finally {
        scanning = false;
      }
    }, 220);

    return () => {
      cancelled = true;
      if (scanIntervalRef.current) {
        clearInterval(scanIntervalRef.current);
        scanIntervalRef.current = null;
      }
    };
  }, [mode, hasPermission, stoppedReason, showManualInput, disabled, decodeCurrentQrFrame, stopCamera]);

  const handleCaptureClick = async () => {
    if (!onCaptureOrScan) return;
    setScanHint('');

    if (showManualInput && manualInput.trim()) {
      const tok = extractQrToken(manualInput.trim());
      setManualInput('');
      onCaptureOrScan(tok);
      return;
    }

    if (mode === 'face') {
      const video = videoRef.current;
      if (video && video.readyState >= 2 && video.videoWidth > 0 && video.videoHeight > 0) {
        const canvas = document.createElement('canvas');
        canvas.width = video.videoWidth;
        canvas.height = video.videoHeight;
        const ctx = canvas.getContext('2d');
        if (ctx) {
          ctx.drawImage(video, 0, 0, canvas.width, canvas.height);
        }
        let frameData = canvas.toDataURL('image/jpeg', 0.95);
        // Clear temporary canvas buffer & shut down front camera immediately after capture!
        canvas.width = 0;
        canvas.height = 0;
        stopCamera('CAPTURED');
        try {
          await onCaptureOrScan(frameData);
        } finally {
          frameData = '';
        }
      } else {
        setScanHint('Camera video stream is not ready yet. Wait a moment and try again.');
      }
      return;
    }

    const decodedToken = await decodeCurrentQrFrame();
    if (decodedToken) {
      lastDecodedRef.current = { value: decodedToken, at: Date.now() };
      stopCamera('CAPTURED');
      onCaptureOrScan(decodedToken);
    } else {
      setScanHint('No QR code detected in the camera frame. Hold the QR code steady inside the box and try again.');
    }
  };

  const handleCloseCamera = () => {
    stopCamera('CANCELLED');
    if (onCancel) onCancel();
  };

  if (stoppedReason && !showManualInput) {
    return (
      <div className="p-6 rounded-2xl bg-[#111315] border border-[#272A2E] text-center space-y-4">
        <div className="w-12 h-12 rounded-full bg-[#1D2022] border border-[#303236] text-[#D4FF00] flex items-center justify-center mx-auto">
          <Camera className="w-6 h-6" />
        </div>
        <div className="space-y-1">
          <h4 className="text-sm font-bold text-[#F5F5F5]">
            {stoppedReason === 'CAPTURED'
              ? isProcessing
                ? mode === 'qr'
                  ? 'QR Captured — Camera Stopped'
                  : 'Face Captured — Camera Stopped'
                : 'Capture Complete — Camera Released'
              : stoppedReason === 'BACKGROUND'
              ? 'Camera Paused for Privacy'
              : 'Camera Stopped'}
          </h4>
          <p className="text-xs text-[#9CA3AF]">
            {stoppedReason === 'CAPTURED' && isProcessing
              ? 'Processing securely on the server. Your camera is no longer active.'
              : stoppedReason === 'BACKGROUND'
              ? 'Camera access was automatically released when you left the page. Tap below to restart.'
              : 'Camera tracks have been stopped. Tap below to explicitly restart.'}
          </p>
        </div>
        {!disabled && !isProcessing && (
          <div className="flex flex-wrap items-center justify-center gap-3 pt-1">
            <Button
              variant="primary"
              size="sm"
              icon={<RefreshCw className="w-3.5 h-3.5" />}
              onClick={startCamera}
            >
              {mode === 'qr' ? 'Restart QR Scanner' : 'Restart Camera'}
            </Button>
            {mode === 'qr' && (
              <Button
                variant="outline"
                size="sm"
                icon={<QrCode className="w-3.5 h-3.5" />}
                onClick={() => setShowManualInput(true)}
              >
                Enter Code Manually
              </Button>
            )}
          </div>
        )}
      </div>
    );
  }

  if (hasPermission === false) {
    return (
      <div className="p-6 rounded-2xl bg-red-50 dark:bg-red-950/40 border border-red-200 dark:border-red-800 text-center space-y-4">
        <div className="w-12 h-12 rounded-full bg-red-100 dark:bg-red-900/60 text-red-600 dark:text-red-400 flex items-center justify-center mx-auto">
          <AlertCircle className="w-6 h-6" />
        </div>
        <div className="space-y-1">
          <h4 className="text-sm font-bold text-red-900 dark:text-red-200">
            Camera Permission Denied
          </h4>
          <p className="text-xs text-red-700 dark:text-red-300">
            {mode === 'qr'
              ? 'Camera access is required to scan the attendance QR.'
              : 'Camera access is required for face verification.'}
          </p>
        </div>

        <div className="flex flex-col sm:flex-row items-center justify-center gap-3 pt-2">
          <Button
            variant="outline"
            size="sm"
            icon={<RefreshCw className="w-3.5 h-3.5" />}
            onClick={startCamera}
            className="bg-white dark:bg-slate-900"
          >
            Try Again
          </Button>
          {mode === 'qr' && (
            <Button
              variant="outline"
              size="sm"
              icon={<QrCode className="w-3.5 h-3.5" />}
              onClick={() => setShowManualInput(!showManualInput)}
              className="bg-white dark:bg-slate-900"
            >
              Enter Code Manually
            </Button>
          )}
        </div>

        {showManualInput && mode === 'qr' && (
          <div className="mt-4 pt-4 border-t border-red-200 dark:border-red-900 space-y-3 max-w-sm mx-auto">
            <input
              type="text"
              placeholder="Paste backend QR token here..."
              value={manualInput}
              onChange={(e) => setManualInput(e.target.value)}
              className="w-full px-3 py-2 text-xs rounded-lg border border-slate-300 dark:border-slate-700 bg-white dark:bg-slate-900 text-slate-900 dark:text-slate-100"
            />
            <Button
              variant="primary"
              size="sm"
              disabled={!manualInput.trim() || isProcessing}
              onClick={handleCaptureClick}
            >
              Submit Manual QR
            </Button>
          </div>
        )}
      </div>
    );
  }

  return (
    <div className="space-y-4">
      {!showManualInput && (
        <div className="relative w-full aspect-4/3 max-w-md mx-auto bg-slate-950 rounded-2xl overflow-hidden border-2 border-slate-800 shadow-xl flex items-center justify-center">
          <video
            ref={videoRef}
            autoPlay
            playsInline
            muted
            className="w-full h-full object-cover"
          />

          {mode === 'qr' ? (
            <div className="absolute inset-0 flex items-center justify-center">
              <div className="relative w-52 h-52 border-2 border-dashed border-blue-500/80 rounded-xl flex items-center justify-center bg-blue-500/5 backdrop-blur-[1px]">
                <div className="absolute top-0 left-0 w-4 h-4 border-t-2 border-l-2 border-blue-500" />
                <div className="absolute top-0 right-0 w-4 h-4 border-t-2 border-r-2 border-blue-500" />
                <div className="absolute bottom-0 left-0 w-4 h-4 border-b-2 border-l-2 border-blue-500" />
                <div className="absolute bottom-0 right-0 w-4 h-4 border-b-2 border-r-2 border-blue-500" />
                <div className="w-full h-0.5 bg-blue-500/70 animate-pulse shadow-sm shadow-blue-500" />
              </div>
            </div>
          ) : (
            <div className="absolute inset-0 flex items-center justify-center">
              <div className="w-48 h-60 rounded-full border-2 border-dashed border-emerald-500/80 flex items-center justify-center bg-emerald-500/5 backdrop-blur-[1px]">
                <Camera className="w-8 h-8 text-emerald-400/60" />
              </div>
            </div>
          )}

          <div className="absolute top-3 left-3 px-2.5 py-1 rounded-full bg-slate-900/80 backdrop-blur-md border border-slate-700/60 text-[10px] font-bold text-slate-200 flex items-center space-x-1.5">
            <span className="w-2 h-2 rounded-full bg-emerald-500 animate-ping" />
            <span>Camera Active</span>
          </div>

          {statusText && (
            <div className="absolute bottom-3 px-3 py-1 rounded-lg bg-slate-900/90 border border-slate-800 text-[11px] font-semibold text-slate-300">
              {statusText}
            </div>
          )}
        </div>
      )}

      <div className="text-center space-y-3">
        <p className="text-xs font-semibold text-slate-700 dark:text-slate-300">{instructions}</p>

        {scanHint && (
          <p className="text-xs font-medium text-amber-700 dark:text-amber-300 bg-amber-50 dark:bg-amber-950/50 border border-amber-200 dark:border-amber-800 rounded-lg px-3 py-2 max-w-md mx-auto">
            {scanHint}
          </p>
        )}

        <div className="flex flex-wrap items-center justify-center gap-3">
          {!showManualInput && (
            <Button
              variant="primary"
              size="md"
              icon={isProcessing ? <RefreshCw className="w-4 h-4 animate-spin" /> : <CheckCircle2 className="w-4 h-4" />}
              disabled={isProcessing || hasPermission === null}
              onClick={handleCaptureClick}
            >
              {isProcessing
                ? mode === 'qr'
                  ? 'Validating QR...'
                  : 'Verifying Face Biometrics...'
                : mode === 'qr'
                ? 'Scan & Verify QR'
                : 'Capture & Verify Face'}
            </Button>
          )}

          <Button
            variant="outline"
            size="md"
            icon={<XCircle className="w-4 h-4" />}
            onClick={handleCloseCamera}
          >
            {mode === 'qr' ? 'Close Scanner' : 'Stop Camera'}
          </Button>

          {mode === 'qr' && (
            <Button
              variant="outline"
              size="md"
              onClick={() => {
                if (showManualInput) {
                  setShowManualInput(false);
                  startCamera();
                } else {
                  setShowManualInput(true);
                }
              }}
            >
              {showManualInput ? 'Use Camera' : 'Manual Token'}
            </Button>
          )}
        </div>

        {showManualInput && mode === 'qr' && (
          <div className="mt-3 p-3 bg-slate-50 dark:bg-slate-800/50 rounded-xl border border-slate-200 dark:border-slate-700 space-y-2 max-w-md mx-auto">
            <input
              type="text"
              placeholder="Paste session QR token here..."
              value={manualInput}
              onChange={(e) => setManualInput(e.target.value)}
              className="w-full px-3 py-2 text-xs rounded-lg border border-slate-300 dark:border-slate-700 bg-white dark:bg-slate-900 text-slate-900 dark:text-slate-100"
            />
            <Button
              variant="primary"
              size="sm"
              disabled={!manualInput.trim() || isProcessing}
              onClick={handleCaptureClick}
            >
              Validate Entered QR
            </Button>
          </div>
        )}
      </div>
    </div>
  );
};
