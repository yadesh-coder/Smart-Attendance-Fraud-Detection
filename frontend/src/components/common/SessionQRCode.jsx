import React, { useEffect, useRef, useState } from 'react';
import { QRCodeSVG } from 'qrcode.react';
import { QrCode, RefreshCw, AlertCircle } from 'lucide-react';
import { SessionCountdownTimer } from './SessionCountdownTimer';

export const SessionQRCode = ({
  sessionId,
  sessionToken,
  qrData,
  attendanceCode,
  expiresAt,
  qrRotationIntervalSeconds = 60,
  serverOffsetMs = 0,
  endAt,
  endTime,
  sessionDate,
  status = 'LIVE',
  onRefresh,
  onQrExpire,
  className = '',
}) => {
  const isLive = status === 'LIVE' || status === 'ACTIVE';
  // Never fall back to numeric sessionId, which would render an invalid scannable QR code.
  const effectiveData = qrData || sessionToken || '';
  const intervalSeconds = Number(qrRotationIntervalSeconds) > 0 ? Number(qrRotationIntervalSeconds) : 60;

  const [qrSecondsLeft, setQrSecondsLeft] = useState(null);
  const expiredTokenKeyRef = useRef(null);
  const onQrExpireRef = useRef(onQrExpire);
  onQrExpireRef.current = onQrExpire;

  useEffect(() => {
    if (!isLive || !expiresAt) {
      setQrSecondsLeft(null);
      expiredTokenKeyRef.current = null;
      return undefined;
    }

    const targetMs = new Date(expiresAt).getTime();
    if (!Number.isFinite(targetMs) || targetMs <= 0) {
      setQrSecondsLeft(null);
      return undefined;
    }

    const expiryKey = `${effectiveData}|${expiresAt}`;
    const tick = () => {
      const remainingMs = targetMs - (Date.now() + (serverOffsetMs || 0));
      const sec = Math.max(0, Math.min(intervalSeconds, Math.ceil(remainingMs / 1000)));
      setQrSecondsLeft(sec);
      if (remainingMs <= 0 && expiredTokenKeyRef.current !== expiryKey) {
        expiredTokenKeyRef.current = expiryKey;
        if (onQrExpireRef.current) {
          onQrExpireRef.current();
        }
      }
    };

    tick();
    const timer = setInterval(tick, 250);
    return () => clearInterval(timer);
  }, [isLive, expiresAt, effectiveData, intervalSeconds, serverOffsetMs]);

  const qrProgressPct = qrSecondsLeft === null
    ? 0
    : Math.max(0, Math.min(100, (qrSecondsLeft / intervalSeconds) * 100));

  return (
    <div className={`flex flex-col items-center justify-center w-full space-y-4 ${className}`}>
      {/* Header Label */}
      <div className="flex items-center gap-2 text-[11px] font-semibold uppercase tracking-[0.14em] text-[#A1A1AA]">
        {isLive ? (
          <span className="w-2 h-2 rounded-full bg-[#D4FF00] animate-pulse" />
        ) : (
          <span className="w-2 h-2 rounded-full bg-[#858B92]" />
        )}
        <span>{isLive ? 'Live Session QR' : 'Session QR'}</span>
      </div>

      {/* SOLID WHITE QR Surface ONLY when a live QR code is rendered (for reliable camera scanning) */}
      <div
        className={`relative w-64 h-64 sm:w-72 sm:h-72 p-4 rounded-2xl border border-[#303236] flex items-center justify-center ${
          isLive && effectiveData ? 'qr-surface' : 'bg-[#111315]'
        }`}
      >
        {isLive && effectiveData ? (
          <QRCodeSVG
            value={effectiveData}
            size={240}
            level="H"
            includeMargin={true}
            bgColor="#FFFFFF"
            fgColor="#000000"
            className="w-full h-full"
          />
        ) : !isLive ? (
          <div className="flex flex-col items-center justify-center text-center p-4 space-y-2 text-[#858B92]">
            <AlertCircle className="w-9 h-9 text-[#858B92]" />
            <p className="text-xs font-bold text-[#F5F5F5]">
              {status === 'SCHEDULED'
                ? 'Scheduled — not started yet.'
                : status === 'CREATED'
                ? 'Session has not started.'
                : status === 'CLOSED'
                ? 'Attendance session closed.'
                : status === 'CANCELLED'
                ? 'Attendance session cancelled.'
                : status === 'MISSED_REVIEW'
                ? 'Session window missed — review required.'
                : status === 'COMPLETED'
                ? 'Attendance session completed.'
                : 'Session Inactive'}
            </p>
            <p className="text-[11px] text-[#858B92]">
              {status === 'SCHEDULED'
                ? 'QR and manual code activate automatically at the scheduled start time.'
                : status === 'CREATED'
                ? 'Start the session to display the QR code.'
                : status === 'MISSED_REVIEW'
                ? 'No students were automatically marked absent.'
                : 'QR verification is inactive.'}
            </p>
          </div>
        ) : (
          <div className="flex flex-col items-center justify-center text-center p-4 text-[#858B92] space-y-2">
            <QrCode className="w-9 h-9 animate-pulse text-[#D4FF00]" />
            <p className="text-xs font-semibold text-[#F5F5F5]">Waiting for QR Token</p>
          </div>
        )}
      </div>

      {isLive && (
        <div className="w-full space-y-3 text-center">
          {effectiveData && qrSecondsLeft !== null && (
            <div className="space-y-1.5 px-1" data-testid="qr-rotation-countdown">
              <div className="flex items-center justify-between text-[11px] font-semibold">
                <span className="text-[#A1A1AA]">
                  {qrSecondsLeft > 0 ? 'QR refreshes in' : 'Refreshing QR...'}
                </span>
                <span
                  className={`font-mono tabular-nums ${
                    qrSecondsLeft <= 10 ? 'text-amber-400' : 'text-[#D4FF00]'
                  }`}
                >
                  {qrSecondsLeft}s
                </span>
              </div>
              <div className="h-1.5 w-full rounded-full bg-[#1D2022] overflow-hidden border border-[#303236]">
                <div
                  className={`h-full transition-all duration-200 ${
                    qrSecondsLeft <= 10 ? 'bg-amber-400' : 'bg-[#D4FF00]'
                  }`}
                  style={{ width: `${qrProgressPct}%` }}
                />
              </div>
            </div>
          )}

          {attendanceCode && (
            <div className="p-3.5 rounded-xl bg-[#111315] border border-[#303236]">
              <p className="text-[10px] font-semibold text-[#858B92] uppercase tracking-[0.16em]">
                Manual Attendance Code
              </p>
              <p className="text-[28px] font-mono font-bold text-[#D4FF00] tracking-[0.28em] tabular-nums mt-0.5 pl-[0.28em]">
                {attendanceCode}
              </p>
            </div>
          )}

          <div className="flex justify-center">
            <SessionCountdownTimer
              endAt={endAt}
              endTime={endTime}
              sessionDate={sessionDate}
              expiresAt={endAt || endTime ? undefined : expiresAt}
              status={status}
              size="md"
              onExpire={onRefresh}
            />
          </div>

          <p className="text-[11px] text-[#858B92]">
            Scan QR or enter the 6-digit code to verify attendance.
          </p>
        </div>
      )}

      {isLive && onRefresh && (
        <button
          type="button"
          onClick={onRefresh}
          className="inline-flex items-center gap-1.5 text-xs font-semibold text-[#A1A1AA] hover:text-[#D4FF00] transition-colors cursor-pointer min-h-[36px] px-3 rounded-lg hover:bg-[#1D2022]"
        >
          <RefreshCw className="w-3.5 h-3.5" />
          <span>Refresh Session</span>
        </button>
      )}
    </div>
  );
};
