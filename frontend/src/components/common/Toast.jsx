import React from 'react';
import { CheckCircle2, AlertOctagon, AlertTriangle, Info, X } from 'lucide-react';
import { useToast } from '../../context/ToastContext';

export const ToastContainer = () => {
  const { toasts, removeToast } = useToast();

  if (toasts.length === 0) return null;

  return (
    <div className="fixed bottom-20 lg:bottom-5 right-4 sm:right-5 z-50 flex flex-col gap-2.5 max-w-sm w-[calc(100%-2rem)] sm:w-full pointer-events-none">
      {toasts.map((toast) => (
        <ToastItem key={toast.id} toast={toast} onClose={() => removeToast(toast.id)} />
      ))}
    </div>
  );
};

const ToastItem = ({ toast, onClose }) => {
  const icons = {
    success: <CheckCircle2 className="w-4 h-4 text-[#4ADE80]" />,
    error: <AlertOctagon className="w-4 h-4 text-[#F87171]" />,
    warning: <AlertTriangle className="w-4 h-4 text-[#F59E0B]" />,
    info: <Info className="w-4 h-4 text-[#60A5FA]" />,
  };

  const borders = {
    success: 'border-[#4ADE80]/30',
    error: 'border-[#F87171]/35',
    warning: 'border-[#F59E0B]/35',
    info: 'border-[#60A5FA]/30',
  };

  return (
    <div className={`pointer-events-auto flex items-start p-3.5 bg-[#1D2022] rounded-xl border ${borders[toast.type] || 'border-[#303236]'} shadow-xl transition-all sa-page-enter`}>
      <div className="shrink-0 mr-2.5 mt-0.5">{icons[toast.type] || icons.info}</div>
      <div className="flex-1 mr-2 min-w-0">
        <h5 className="text-xs font-semibold text-[#F5F5F5]">{toast.title}</h5>
        {toast.message && <p className="text-xs text-[#A1A1AA] mt-0.5 leading-snug">{toast.message}</p>}
      </div>
      <button type="button" onClick={onClose} aria-label="Dismiss" className="p-1 text-[#858B92] hover:text-[#F5F5F5] cursor-pointer">
        <X className="w-3.5 h-3.5" />
      </button>
    </div>
  );
};
