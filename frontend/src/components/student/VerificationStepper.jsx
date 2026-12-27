import React from 'react';
import { QrCode, Camera, MapPin, Smartphone, ShieldCheck, CheckCircle2 } from 'lucide-react';

export const VerificationStepper = ({
  currentStep,
  stepStatuses = {},
}) => {
  const steps = [
    { id: 'qr', label: 'QR / Code', icon: QrCode },
    { id: 'face', label: 'Face', icon: Camera },
    { id: 'location', label: 'Location', icon: MapPin },
    { id: 'device', label: 'Device', icon: Smartphone },
    { id: 'fraud', label: 'Fraud Check', icon: ShieldCheck },
    { id: 'summary', label: 'Result', icon: CheckCircle2 },
  ];

  const effectiveStep = currentStep === 'result' ? 'summary' : currentStep;
  const currentIndex = steps.findIndex((s) => s.id === effectiveStep);

  return (
    <div className="w-full bg-[#17191B] border border-[#303236] rounded-2xl p-4">
      <div className="grid grid-cols-6 gap-2">
        {steps.map((step, idx) => {
          const Icon = step.icon;
          const isCurrent = step.id === effectiveStep;
          const isPassed = idx < currentIndex;
          const stepStatus = stepStatuses[step.id];

          let badgeStyle = 'bg-[#111315] text-[#858B92] border-[#303236]';
          if (isCurrent) {
            badgeStyle = 'bg-[#D4FF00] text-[#0B0D0E] border-[#D4FF00]';
          } else if (isPassed || stepStatus === 'VERIFIED' || stepStatus === 'SAFE') {
            badgeStyle = 'bg-[#4ADE80]/15 text-[#4ADE80] border-[#4ADE80]/40';
          } else if (stepStatus === 'FAILED' || stepStatus === 'REJECTED') {
            badgeStyle = 'bg-[#F87171]/15 text-[#F87171] border-[#F87171]/40';
          } else if (stepStatus === 'SUSPICIOUS') {
            badgeStyle = 'bg-[#F59E0B]/15 text-[#F59E0B] border-[#F59E0B]/40';
          }

          return (
            <div key={step.id} className="flex flex-col items-center text-center gap-1.5">
              <div className={`w-9 h-9 rounded-xl border flex items-center justify-center transition-colors ${badgeStyle}`}>
                <Icon className="w-4 h-4" />
              </div>
              <span
                className={`text-[10px] font-medium leading-tight hidden sm:block ${
                  isCurrent ? 'text-[#D4FF00] font-semibold' : isPassed ? 'text-[#F5F5F5]' : 'text-[#858B92]'
                }`}
              >
                {idx + 1}. {step.label}
              </span>
            </div>
          );
        })}
      </div>
    </div>
  );
};
