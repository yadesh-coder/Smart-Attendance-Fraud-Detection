import React from 'react';
import { AlertCircle, RefreshCw } from 'lucide-react';
import { Button } from './Button';

export const ErrorState = ({
  title = 'Unable to load data',
  message = 'A connection or server error prevented this section from loading.',
  onRetry,
  className = '',
}) => {
  return (
    <div
      className={`flex flex-col items-center justify-center p-8 text-center bg-[#17191B] border border-[#F87171]/30 rounded-2xl ${className}`}
    >
      <div className="p-3 rounded-xl bg-[#F87171]/12 text-[#F87171] mb-3">
        <AlertCircle className="w-6 h-6" />
      </div>
      <h4 className="font-display text-sm font-semibold text-[#F5F5F5]">{title}</h4>
      <p className="text-xs text-[#A1A1AA] mt-1 max-w-md">{message}</p>
      {onRetry && (
        <div className="mt-4">
          <Button
            variant="outline"
            size="sm"
            icon={<RefreshCw className="w-3.5 h-3.5" />}
            onClick={onRetry}
          >
            Try Again
          </Button>
        </div>
      )}
    </div>
  );
};
