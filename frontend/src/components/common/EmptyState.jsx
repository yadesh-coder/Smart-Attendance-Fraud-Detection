import React from 'react';
import { Inbox } from 'lucide-react';
import { Button } from './Button';

export const EmptyState = ({
  icon,
  title = 'No data found',
  description = 'There are no records matching your criteria right now.',
  actionLabel,
  onAction,
  className = '',
}) => {
  return (
    <div
      className={`flex flex-col items-center justify-center p-10 text-center bg-[#17191B] border border-dashed border-[#303236] rounded-2xl ${className}`}
    >
      <div className="p-3 rounded-xl bg-[#1D2022] border border-[#303236] text-[#858B92] mb-3">
        {icon || <Inbox className="w-6 h-6" />}
      </div>
      <h4 className="font-display text-sm font-semibold text-[#F5F5F5]">{title}</h4>
      <p className="text-xs text-[#858B92] mt-1 max-w-sm leading-relaxed">{description}</p>
      {actionLabel && onAction && (
        <div className="mt-4">
          <Button variant="primary" size="sm" onClick={onAction}>
            {actionLabel}
          </Button>
        </div>
      )}
    </div>
  );
};
