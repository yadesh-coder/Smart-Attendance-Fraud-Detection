import React from 'react';
import { useNavigate } from 'react-router-dom';
import { ShieldOff, ArrowLeft } from 'lucide-react';
import { PageHeader } from '../layout/PageHeader';
import { Card } from './Card';
import { Button } from './Button';

export const isCloudDemoMode = () =>
  import.meta.env?.VITE_BACKEND_MODE === 'cloud_demo';

export const CloudDemoBanner = ({ feature, compact = false }) => (
  <div
    className={`rounded-xl border border-[#D4FF00]/25 bg-[#14170D] text-[#D4FF00] flex items-start gap-2.5 ${
      compact ? 'px-3 py-2 text-[11px]' : 'px-4 py-3 text-xs'
    }`}
  >
    <ShieldOff className={`${compact ? 'w-3.5 h-3.5' : 'w-4 h-4'} shrink-0 mt-0.5`} />
    <span>
      {feature ? `${feature}: ` : ''}Available during a live demonstration.
    </span>
  </div>
);

export const CloudDemoRestrictionCard = ({
  title = 'Read-Only Cloud Demo',
  subtitle = 'This action is disabled in the lightweight recruiter demonstration.',
  feature,
  message,
  backPath,
  backLabel = 'Go Back',
}) => {
  const navigate = useNavigate();

  return (
    <div className="space-y-6 max-w-2xl mx-auto">
      <PageHeader title={title} subtitle={subtitle} />
      <Card>
        <div className="p-6 sm:p-8 text-center space-y-4">
          <div className="w-12 h-12 rounded-2xl bg-[#191F09] border border-[#D4FF00]/30 text-[#D4FF00] flex items-center justify-center mx-auto">
            <ShieldOff className="w-5 h-5" />
          </div>
          <div className="space-y-1.5">
            <h3 className="text-sm font-semibold text-[#F5F5F5]">
              {feature ? `${feature} is disabled` : 'Action disabled'}
            </h3>
            <p className="text-xs text-[#A1A1AA] max-w-md mx-auto leading-relaxed">
              {message ||
                'Available during a live demonstration. This read-only cloud environment uses synthetic data and never activates cameras, GPS, device fingerprinting, or database writes.'}
            </p>
          </div>
          <div>
            <Button
              variant="outline"
              size="sm"
              icon={<ArrowLeft className="w-3.5 h-3.5" />}
              onClick={() => (backPath ? navigate(backPath) : navigate(-1))}
            >
              {backLabel}
            </Button>
          </div>
        </div>
      </Card>
    </div>
  );
};
