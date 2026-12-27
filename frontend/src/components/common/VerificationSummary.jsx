import React from 'react';
import { VerificationStatus } from './VerificationStatus';
import { QrCode, Camera, MapPin, Smartphone } from 'lucide-react';

export const VerificationSummaryComponent = ({
  summary,
  qrStatus,
  faceStatus,
  locationStatus,
  deviceStatus,
}) => {
  const qr = summary?.qrStatus || qrStatus || 'NOT_AVAILABLE';
  const face = summary?.faceStatus || faceStatus || 'NOT_AVAILABLE';
  const location = summary?.locationStatus || locationStatus || 'NOT_AVAILABLE';
  const device = summary?.deviceStatus || deviceStatus || 'NOT_AVAILABLE';

  const items = [
    {
      id: 'qr',
      label: 'QR Verification',
      subtitle: qr !== 'NOT_AVAILABLE' ? `Signal: ${qr}` : 'Session QR code scan',
      icon: QrCode,
      status: qr,
    },
    {
      id: 'face',
      label: 'Face Verification',
      subtitle: face !== 'NOT_AVAILABLE' ? `Signal: ${face}` : 'Live facial biometric check',
      icon: Camera,
      status: face,
    },
    {
      id: 'location',
      label: 'Location Verification',
      subtitle: location !== 'NOT_AVAILABLE' ? `Signal: ${location}` : 'Classroom geofence match',
      icon: MapPin,
      status: location,
    },
    {
      id: 'device',
      label: 'Device Verification',
      subtitle: device !== 'NOT_AVAILABLE' ? `Signal: ${device}` : 'Registered hardware client check',
      icon: Smartphone,
      status: device,
    },
  ];

  return (
    <div className="space-y-2.5">
      {items.map((item) => {
        const Icon = item.icon;
        return (
          <div
            key={item.id}
            className="flex items-center justify-between p-3 rounded-xl border border-slate-200 dark:border-slate-800 bg-slate-50/70 dark:bg-slate-800/40 text-xs"
          >
            <div className="flex items-center space-x-3">
              <div className="w-8 h-8 rounded-lg bg-[#191F09] text-[#D4FF00] flex items-center justify-center shrink-0">
                <Icon className="w-4 h-4" />
              </div>
              <div>
                <p className="font-bold text-slate-900 dark:text-slate-100">{item.label}</p>
                <p className="text-[11px] text-slate-500 dark:text-slate-400">{item.subtitle}</p>
              </div>
            </div>
            <VerificationStatus status={item.status} />
          </div>
        );
      })}
    </div>
  );
};
