import React from 'react';
import { Filter as FilterIcon, ChevronDown } from 'lucide-react';

export const Filter = ({
  options,
  value,
  onChange,
  label = 'All Statuses',
  className = '',
}) => {
  return (
    <div className={`relative inline-flex items-center ${className}`}>
      <div className="absolute inset-y-0 left-0 pl-2.5 flex items-center pointer-events-none text-[#71717A]">
        <FilterIcon className="w-3.5 h-3.5" />
      </div>
      <select
        value={value}
        onChange={(e) => onChange(e.target.value)}
        className="text-xs rounded-lg border border-[#272A2E] bg-[#14171A] text-[#E4E4E7] pl-8 pr-8 py-2 min-h-[36px] focus:outline-none focus:border-[#D4FF00]/70 focus:ring-2 focus:ring-[#D4FF00]/15 appearance-none cursor-pointer transition-colors hover:border-[#3A3E44]"
      >
        <option value="" className="bg-[#14171A] text-[#E4E4E7]">
          {label}
        </option>
        {options.map((opt) => (
          <option key={opt.value} value={opt.value} className="bg-[#14171A] text-[#E4E4E7]">
            {opt.label}
          </option>
        ))}
      </select>
      <div className="absolute inset-y-0 right-0 pr-2.5 flex items-center pointer-events-none text-[#71717A]">
        <ChevronDown className="w-3.5 h-3.5" />
      </div>
    </div>
  );
};
