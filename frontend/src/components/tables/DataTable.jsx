import React from 'react';
import { EmptyState } from '../common/EmptyState';
import { LoadingSpinner } from '../common/LoadingSpinner';

export function DataTable({
  columns,
  data,
  isLoading = false,
  emptyTitle = 'No records available',
  emptyDescription = 'There is currently no data to show in this view.',
  onRowClick,
  keyExtractor,
}) {
  if (isLoading) {
    return (
      <div className="bg-[#17191B] border border-[#303236] rounded-2xl p-10 flex justify-center">
        <LoadingSpinner label="Loading data..." size="md" />
      </div>
    );
  }

  if (data.length === 0) {
    return <EmptyState title={emptyTitle} description={emptyDescription} />;
  }

  return (
    <div className="w-full overflow-x-auto rounded-xl border border-[#272A2E] bg-[#17191B]">
      <table className="w-full text-left border-collapse text-[13px]">
        <thead>
          <tr className="bg-[#111315] border-b border-[#272A2E] text-[#858B92] font-medium text-[11px] uppercase tracking-wider">
            {columns.map((col, idx) => (
              <th key={idx} className={`py-3 px-3 whitespace-nowrap ${col.className || ''}`}>
                {col.header}
              </th>
            ))}
          </tr>
        </thead>
        <tbody className="divide-y divide-[#232629]">
          {data.map((item) => (
            <tr
              key={keyExtractor(item)}
              onClick={() => onRowClick && onRowClick(item)}
              className={`transition-colors hover:bg-[#1D2022] ${
                onRowClick ? 'cursor-pointer' : ''
              }`}
            >
              {columns.map((col, idx) => (
                <td key={idx} className={`py-3 px-3 text-[#E4E4E7] ${col.className || ''}`}>
                  {col.cell ? col.cell(item) : col.accessorKey ? String(item[col.accessorKey] ?? '') : ''}
                </td>
              ))}
            </tr>
          ))}
        </tbody>
      </table>
    </div>
  );
}
