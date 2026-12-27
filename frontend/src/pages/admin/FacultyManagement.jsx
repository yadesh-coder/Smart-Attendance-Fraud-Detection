import React, { useState, useEffect, useLayoutEffect, useRef, useCallback } from 'react';
import { createPortal } from 'react-dom';
import { useNavigate } from 'react-router-dom';
import { PageHeader } from '../../components/layout/PageHeader';
import { Button } from '../../components/common/Button';
import { CloudDemoBanner, isCloudDemoMode } from '../../components/common/CloudDemoRestrictionCard';
import { EmptyState } from '../../components/common/EmptyState';
import { LoadingSpinner } from '../../components/common/LoadingSpinner';
import { ErrorState } from '../../components/common/ErrorState';
import { SearchBar } from '../../components/tables/SearchBar';
import { Filter } from '../../components/tables/Filter';
import { DataTable } from '../../components/tables/DataTable';
import { StatusBadge } from '../../components/common/StatusBadge';
import { useToast } from '../../context/ToastContext';
import { UserPlus, Eye, Edit, Trash2, AlertCircle } from 'lucide-react';
import { adminService } from '../../services/adminService';

export const FacultyManagement = () => {
  const navigate = useNavigate();
  const { addToast } = useToast();
  const [search, setSearch] = useState('');
  const [departmentFilter, setDepartmentFilter] = useState('');
  const [statusFilter, setStatusFilter] = useState('');

  const [loading, setLoading] = useState(true);
  const [error, setError] = useState(false);
  const [facultyList, setFacultyList] = useState([]);

  // Row-anchored delete confirmation state keyed by faculty member ID
  const [selectedFacultyId, setSelectedFacultyId] = useState(null);
  const [deleting, setDeleting] = useState(false);
  const [popoverCoords, setPopoverCoords] = useState(null);
  const removeButtonRefs = useRef({});
  const popoverRef = useRef(null);

  const facultyToDelete =
    selectedFacultyId != null
      ? facultyList.find((item) => item.id === selectedFacultyId) || null
      : null;

  const fetchFaculty = async () => {
    setLoading(true);
    setError(false);
    try {
      const data = await adminService.getFacultyList();
      setFacultyList(data || []);
    } catch {
      setError(true);
    } finally {
      setLoading(false);
    }
  };

  useEffect(() => {
    fetchFaculty();
  }, []);

  const handleCloseDeletePopover = useCallback(() => {
    if (deleting) return;
    setSelectedFacultyId(null);
    setPopoverCoords(null);
  }, [deleting]);

  const updatePopoverPosition = useCallback(() => {
    if (selectedFacultyId == null) {
      setPopoverCoords(null);
      return;
    }

    const anchorEl = removeButtonRefs.current[selectedFacultyId];
    if (!anchorEl || !document.body.contains(anchorEl)) {
      setPopoverCoords(null);
      return;
    }

    const anchorRect = anchorEl.getBoundingClientRect();
    const popoverRect = popoverRef.current?.getBoundingClientRect();
    const popoverWidth = popoverRect?.width || 320;
    const popoverHeight = popoverRect?.height || 168;
    const gap = 10;
    const margin = 12;

    const spaceLeft = anchorRect.left - margin;
    const spaceRight = window.innerWidth - anchorRect.right - margin;

    let placement = 'left';
    let left;
    let top;

    if (spaceLeft >= popoverWidth + gap) {
      placement = 'left';
      left = anchorRect.left - popoverWidth - gap;
      top = anchorRect.top + anchorRect.height / 2 - popoverHeight / 2;
    } else if (spaceRight >= popoverWidth + gap) {
      placement = 'right';
      left = anchorRect.right + gap;
      top = anchorRect.top + anchorRect.height / 2 - popoverHeight / 2;
    } else {
      const fitsBelow = anchorRect.bottom + gap + popoverHeight <= window.innerHeight - margin;
      placement = fitsBelow ? 'bottom' : 'top';
      left = anchorRect.right - popoverWidth;
      top = fitsBelow
        ? anchorRect.bottom + gap
        : anchorRect.top - popoverHeight - gap;
    }

    const maxLeft = Math.max(margin, window.innerWidth - popoverWidth - margin);
    const maxTop = Math.max(margin, window.innerHeight - popoverHeight - margin);
    left = Math.min(Math.max(margin, left), maxLeft);
    top = Math.min(Math.max(margin, top), maxTop);

    const arrowTop = Math.min(
      Math.max(18, anchorRect.top + anchorRect.height / 2 - top),
      popoverHeight - 18
    );

    setPopoverCoords({ top, left, placement, arrowTop });
  }, [selectedFacultyId]);

  useLayoutEffect(() => {
    if (selectedFacultyId == null) return;
    updatePopoverPosition();
  }, [selectedFacultyId, facultyList, search, departmentFilter, statusFilter, updatePopoverPosition]);

  useEffect(() => {
    if (selectedFacultyId == null) return;

    const handleReposition = () => updatePopoverPosition();
    const handleKeyDown = (e) => {
      if (e.key === 'Escape') handleCloseDeletePopover();
    };
    const handleClickOutside = (e) => {
      const popoverEl = popoverRef.current;
      const anchorEl = removeButtonRefs.current[selectedFacultyId];
      if (
        popoverEl &&
        !popoverEl.contains(e.target) &&
        (!anchorEl || !anchorEl.contains(e.target))
      ) {
        handleCloseDeletePopover();
      }
    };

    window.addEventListener('scroll', handleReposition, true);
    window.addEventListener('resize', handleReposition);
    window.addEventListener('keydown', handleKeyDown);
    document.addEventListener('mousedown', handleClickOutside);

    return () => {
      window.removeEventListener('scroll', handleReposition, true);
      window.removeEventListener('resize', handleReposition);
      window.removeEventListener('keydown', handleKeyDown);
      document.removeEventListener('mousedown', handleClickOutside);
    };
  }, [selectedFacultyId, updatePopoverPosition, handleCloseDeletePopover]);

  const handleOpenDeleteModal = (faculty) => {
    if (deleting) return;
    if (selectedFacultyId === faculty.id) {
      handleCloseDeletePopover();
      return;
    }
    setSelectedFacultyId(faculty.id);
  };

  const handleConfirmDelete = async () => {
    if (!facultyToDelete) return;
    setDeleting(true);
    try {
      const result = await adminService.removeFaculty(facultyToDelete.id);
      if (result.success) {
        addToast('success', 'Faculty Removed', result.message || 'Faculty member removed successfully.');
        setFacultyList((prev) => prev.filter((item) => item.id !== facultyToDelete.id));
        fetchFaculty();
      } else {
        addToast('error', 'Removal Failed', result.message || 'Unable to remove faculty member.');
      }
    } catch (err) {
      addToast('error', 'Removal Failed', err?.message || 'Failed to communicate with administrative backend.');
    } finally {
      setDeleting(false);
      setSelectedFacultyId(null);
      setPopoverCoords(null);
    }
  };

  const filteredData = facultyList.filter((item) => {
    const nameStr = (item.name || '').toLowerCase();
    const empIdStr = (item.employeeId || '').toLowerCase();
    const emailStr = (item.email || '').toLowerCase();
    const deptStr = item.department || '';

    const matchesSearch =
      !search ||
      nameStr.includes(search.toLowerCase()) ||
      empIdStr.includes(search.toLowerCase()) ||
      emailStr.includes(search.toLowerCase());

    const matchesDept =
      !departmentFilter ||
      deptStr === departmentFilter ||
      (departmentFilter === 'CSE' && (deptStr.includes('Computer') || deptStr.includes('CSE'))) ||
      (departmentFilter === 'IT' && (deptStr.includes('Information') || deptStr.includes('IT'))) ||
      (departmentFilter === 'ECE' && (deptStr.includes('Electronics') || deptStr.includes('ECE'))) ||
      (departmentFilter === 'ME' && (deptStr.includes('Mechanical') || deptStr.includes('ME')));

    const matchesStatus = !statusFilter || item.status === statusFilter;

    return matchesSearch && matchesDept && matchesStatus;
  });

  const columns = [
    {
      header: 'Faculty ID',
      accessorKey: 'employeeId',
      cell: (f) => <span className="font-mono text-xs font-semibold text-slate-800 dark:text-slate-200">{f.employeeId || f.id}</span>,
    },
    {
      header: 'Name',
      accessorKey: 'name',
      cell: (f) => <span className="font-semibold text-slate-900 dark:text-slate-100">{f.name}</span>,
    },
    {
      header: 'Email',
      accessorKey: 'email',
    },
    {
      header: 'Department',
      accessorKey: 'department',
    },
    {
      header: 'Assigned Subjects',
      accessorKey: 'assignedSubjectsCount',
      cell: (f) => {
        if (typeof f.assignedSubjectsCount !== 'number') {
          return <span className="text-xs text-slate-400 italic">Unavailable</span>;
        }
        return (
          <span className="inline-flex items-center px-2 py-0.5 rounded-md text-xs font-semibold bg-[#191F09] text-[#D4FF00] border border-[#D4FF00]/25">
            {f.assignedSubjectsCount}
          </span>
        );
      },
    },
    {
      header: 'Status',
      cell: (f) => <StatusBadge status={f.status} />,
    },
    {
      header: 'Actions',
      cell: (f) => (
        <div className="flex items-center space-x-2" onClick={(e) => e.stopPropagation()}>
          <Button
            variant="ghost"
            size="sm"
            icon={<Eye className="w-3.5 h-3.5 text-[#D4FF00]" />}
            onClick={() => navigate(`/admin/faculty/${f.id}`)}
          >
            View
          </Button>
          <Button
            variant="outline"
            size="sm"
            icon={<Edit className="w-3.5 h-3.5" />}
            disabled={isCloudDemoMode()}
            title={isCloudDemoMode() ? 'Available during a live demonstration.' : undefined}
            onClick={() => navigate(`/admin/faculty/${f.id}/edit`)}
          >
            Edit
          </Button>
          <span
            ref={(el) => {
              if (el) {
                removeButtonRefs.current[f.id] = el;
              } else {
                delete removeButtonRefs.current[f.id];
              }
            }}
            className="inline-flex"
          >
            <Button
              variant="danger"
              size="sm"
              icon={<Trash2 className="w-3.5 h-3.5" />}
              disabled={isCloudDemoMode()}
              title={isCloudDemoMode() ? 'Available during a live demonstration.' : undefined}
              onClick={() => handleOpenDeleteModal(f)}
              aria-haspopup="dialog"
              aria-expanded={selectedFacultyId === f.id}
            >
              Remove
            </Button>
          </span>
        </div>
      ),
    },
  ];

  return (
    <div className="space-y-6">
      <PageHeader
        title="Faculty Management"
        subtitle="Provision and manage faculty accounts and departmental subject assignments."
        action={
          <Button
            variant="primary"
            size="sm"
            icon={<UserPlus className="w-4 h-4" />}
            disabled={isCloudDemoMode()}
            title={isCloudDemoMode() ? 'Available during a live demonstration.' : undefined}
            onClick={() => navigate('/admin/faculty/add')}
          >
            Add Faculty
          </Button>
        }
      />

      {isCloudDemoMode() && (
        <CloudDemoBanner compact feature="Faculty creation, editing, and removal" />
      )}

      <div className="flex flex-col sm:flex-row items-center justify-between gap-3">
        <SearchBar value={search} onChange={setSearch} placeholder="Search faculty by ID, name, or email..." />
        <div className="flex items-center gap-2 w-full sm:w-auto">
          <Filter
            value={departmentFilter}
            onChange={setDepartmentFilter}
            label="All Departments"
            options={[
              { label: 'Computer Science', value: 'CSE' },
              { label: 'Information Technology', value: 'IT' },
              { label: 'Electronics & Comm.', value: 'ECE' },
              { label: 'Mechanical Eng.', value: 'ME' },
            ]}
          />
          <Filter
            value={statusFilter}
            onChange={setStatusFilter}
            label="All Statuses"
            options={[
              { label: 'Active', value: 'ACTIVE' },
              { label: 'Inactive', value: 'INACTIVE' },
            ]}
          />
        </div>
      </div>

      {loading ? (
        <div className="py-12 bg-white dark:bg-slate-900 border border-slate-200 dark:border-slate-800 rounded-xl flex justify-center">
          <LoadingSpinner label="Loading Faculty..." size="md" />
        </div>
      ) : error ? (
        <ErrorState
          title="Unable to load data."
          message="Failed to retrieve faculty records from server."
          onRetry={fetchFaculty}
        />
      ) : filteredData.length === 0 ? (
        <EmptyState
          title="No faculty members available."
          description="No faculty members match your query or have been registered in the system yet."
          actionLabel="Add Faculty Member"
          onAction={() => navigate('/admin/faculty/add')}
        />
      ) : (
        <DataTable
          columns={columns}
          data={filteredData}
          keyExtractor={(item) => item.id}
          emptyTitle="No faculty members available."
          emptyDescription="No faculty accounts have been registered."
        />
      )}

      {facultyToDelete &&
        createPortal(
          <div
            ref={popoverRef}
            role="dialog"
            aria-modal="false"
            aria-label={`Remove ${facultyToDelete.name || 'faculty member'}`}
            data-faculty-id={facultyToDelete.id}
            style={{
              position: 'fixed',
              top: popoverCoords ? `${popoverCoords.top}px` : '-9999px',
              left: popoverCoords ? `${popoverCoords.left}px` : '-9999px',
              visibility: popoverCoords ? 'visible' : 'hidden',
            }}
            className="z-50 w-80 max-w-[calc(100vw-24px)] bg-white dark:bg-slate-900 border border-slate-200 dark:border-slate-700 rounded-xl shadow-xl p-4"
            onClick={(e) => e.stopPropagation()}
          >
            {popoverCoords?.placement === 'left' && (
              <span
                aria-hidden="true"
                style={{ top: `${popoverCoords.arrowTop}px` }}
                className="absolute -right-1.5 -translate-y-1/2 w-3 h-3 rotate-45 bg-white dark:bg-slate-900 border-t border-r border-slate-200 dark:border-slate-700"
              />
            )}
            {popoverCoords?.placement === 'right' && (
              <span
                aria-hidden="true"
                style={{ top: `${popoverCoords.arrowTop}px` }}
                className="absolute -left-1.5 -translate-y-1/2 w-3 h-3 rotate-45 bg-white dark:bg-slate-900 border-b border-l border-slate-200 dark:border-slate-700"
              />
            )}
            <div className="flex items-start space-x-3">
              <div className="p-2 rounded-full shrink-0 bg-rose-100 text-rose-600 dark:bg-rose-950 dark:text-rose-400">
                <AlertCircle className="w-4 h-4" />
              </div>
              <div className="min-w-0 flex-1">
                <h3 className="text-sm font-semibold text-slate-900 dark:text-slate-100">
                  Remove Faculty?
                </h3>
                <p className="text-xs text-slate-600 dark:text-slate-300 mt-1 leading-relaxed">
                  Permanently remove <span className="font-semibold">{facultyToDelete.name || 'this faculty member'}</span> and associated faculty-owned data? This action cannot be undone.
                </p>
              </div>
            </div>
            <div className="flex justify-end space-x-2 mt-3 pt-3 border-t border-slate-100 dark:border-slate-800">
              <Button
                variant="outline"
                size="sm"
                onClick={handleCloseDeletePopover}
                disabled={deleting}
              >
                Cancel
              </Button>
              <Button
                variant="danger"
                size="sm"
                onClick={handleConfirmDelete}
                isLoading={deleting}
              >
                Remove Faculty
              </Button>
            </div>
          </div>,
          document.body
        )}
    </div>
  );
};
