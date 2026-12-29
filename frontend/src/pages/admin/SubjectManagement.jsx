import React, { useState, useEffect, useMemo } from 'react';
import { useNavigate } from 'react-router-dom';
import { PageHeader } from '../../components/layout/PageHeader';
import { Button } from '../../components/common/Button';
import { Modal } from '../../components/common/Modal';
import { ConfirmDialog } from '../../components/common/ConfirmDialog';
import { CloudDemoBanner, isCloudDemoMode } from '../../components/common/CloudDemoRestrictionCard';
import { EmptyState } from '../../components/common/EmptyState';
import { LoadingSpinner } from '../../components/common/LoadingSpinner';
import { ErrorState } from '../../components/common/ErrorState';
import { SearchBar } from '../../components/tables/SearchBar';
import { Filter } from '../../components/tables/Filter';
import { DataTable } from '../../components/tables/DataTable';
import { StatusBadge } from '../../components/common/StatusBadge';
import { FormInput } from '../../components/forms/FormInput';
import { useToast } from '../../context/ToastContext';
import { adminService } from '../../services/adminService';
import { Eye, Plus, Trash2, AlertCircle, ChevronLeft, ChevronRight } from 'lucide-react';

const PAGE_SIZE = 10;

const emptySubject = (defaultDept = '') => ({
  code: '',
  name: '',
  department: defaultDept,
  course: 'B.Tech',
  academicYear: String(new Date().getFullYear()),
  semester: '1',
  section: 'A',
  facultyUserId: '',
  status: 'ACTIVE',
});

export const SubjectManagement = () => {
  const navigate = useNavigate();
  const { addToast } = useToast();
  const cloudDemo = isCloudDemoMode();

  const [search, setSearch] = useState('');
  const [deptFilter, setDeptFilter] = useState('');
  const [semesterFilter, setSemesterFilter] = useState('');
  const [page, setPage] = useState(1);

  const [loading, setLoading] = useState(true);
  const [error, setError] = useState(false);
  const [subjects, setSubjects] = useState([]);
  const [departments, setDepartments] = useState([]);
  const [facultyList, setFacultyList] = useState([]);

  // Add modal
  const [addOpen, setAddOpen] = useState(false);
  const [formData, setFormData] = useState(emptySubject());
  const [formError, setFormError] = useState(null);
  const [saving, setSaving] = useState(false);

  // Delete dialog
  const [subjectToDelete, setSubjectToDelete] = useState(null);
  const [deleteError, setDeleteError] = useState(null);
  const [deleting, setDeleting] = useState(false);

  const fetchSubjects = async (forceRefresh = false) => {
    setLoading(true);
    setError(false);
    try {
      const [subRes, deptRes, facRes] = await Promise.all([
        adminService.getSubjectList({ forceRefresh }),
        adminService.getDepartments({ forceRefresh }),
        adminService.getFacultyList({ forceRefresh }),
      ]);
      setSubjects(subRes || []);
      setDepartments(deptRes || []);
      setFacultyList(facRes || []);
    } catch {
      setError(true);
    } finally {
      setLoading(false);
    }
  };

  useEffect(() => {
    fetchSubjects();
  }, []);

  useEffect(() => {
    setPage(1);
  }, [search, deptFilter, semesterFilter]);

  const deptOptions = useMemo(() => {
    const byCode = new Map();
    departments.forEach((d) => {
      const value = (d.code || d.name || '').trim();
      if (!value) return;
      const label = d.code && d.name && d.code !== d.name ? `${d.code} — ${d.name}` : value;
      byCode.set(value.toUpperCase(), { label, value });
    });
    subjects.forEach((s) => {
      const value = (s.department || '').trim();
      if (!value) return;
      const key = value.toUpperCase();
      if (!byCode.has(key)) {
        byCode.set(key, { label: value, value });
      }
    });
    return Array.from(byCode.values()).sort((a, b) => a.label.localeCompare(b.label));
  }, [departments, subjects]);

  const filteredData = useMemo(() => {
    return subjects.filter((item) => {
      const matchesSearch =
        !search ||
        (item.code || '').toLowerCase().includes(search.toLowerCase()) ||
        (item.name || '').toLowerCase().includes(search.toLowerCase());

      const matchesDept = !deptFilter || item.department === deptFilter;
      const matchesSem = !semesterFilter || String(item.semester) === semesterFilter;

      return matchesSearch && matchesDept && matchesSem;
    });
  }, [subjects, search, deptFilter, semesterFilter]);

  const totalPages = Math.max(1, Math.ceil(filteredData.length / PAGE_SIZE));
  const safePage = Math.min(page, totalPages);
  const paginatedData = filteredData.slice((safePage - 1) * PAGE_SIZE, safePage * PAGE_SIZE);

  const openAddModal = () => {
    setFormData(emptySubject(departments[0]?.code || departments[0]?.name || ''));
    setFormError(null);
    setAddOpen(true);
  };

  const handleCreateSubject = async (e) => {
    e.preventDefault();
    setFormError(null);
    if (!formData.code.trim() || !formData.name.trim() || !formData.department.trim() || !formData.section.trim()) {
      setFormError('Subject code, name, department, and section are required.');
      return;
    }
    setSaving(true);
    try {
      await adminService.addSubject({
        subjectCode: formData.code.trim().toUpperCase(),
        subjectName: formData.name.trim(),
        department: formData.department,
        course: formData.course.trim() || 'B.Tech',
        academicYear: formData.academicYear.trim() || String(new Date().getFullYear()),
        semester: formData.semester,
        section: formData.section.trim().toUpperCase(),
        facultyUserId: formData.facultyUserId ? Number(formData.facultyUserId) : null,
        status: formData.status,
      });
      addToast('success', 'Subject Created', `Added ${formData.code.trim().toUpperCase()} - ${formData.name.trim()}.`);
      setAddOpen(false);
      await fetchSubjects(true);
    } catch (err) {
      setFormError(err?.data?.message || err?.message || 'Failed to create subject.');
    } finally {
      setSaving(false);
    }
  };

  const handleConfirmDelete = async () => {
    if (!subjectToDelete) return;
    setDeleting(true);
    setDeleteError(null);
    const res = await adminService.deleteSubject(subjectToDelete.id);
    if (res.success) {
      addToast('success', 'Subject Deleted', res.message);
      setSubjectToDelete(null);
      await fetchSubjects(true);
    } else {
      setDeleteError(res.message);
      addToast('error', 'Delete Restricted', res.message);
    }
    setDeleting(false);
  };

  const columns = [
    {
      header: 'Subject Code',
      accessorKey: 'code',
      cell: (s) => <span className="font-mono text-xs font-semibold text-[#D4FF00]">{s.code}</span>,
    },
    {
      header: 'Subject Name',
      accessorKey: 'name',
      cell: (s) => <span className="font-semibold text-[#F5F5F5]">{s.name}</span>,
    },
    {
      header: 'Department',
      accessorKey: 'department',
    },
    {
      header: 'Sem / Sec',
      cell: (s) => <span className="whitespace-nowrap">Sem {s.semester || 'N/A'} · {s.section || 'N/A'}</span>,
    },
    {
      header: 'Faculty',
      cell: (s) => <span className="text-xs text-[#A1A1AA]">{s.assignedFacultyName || 'Unassigned'}</span>,
    },
    {
      header: 'Academic Year',
      cell: (s) => <span>{s.academicYear || 'N/A'}</span>,
    },
    {
      header: 'Status',
      cell: (s) => <StatusBadge status={s.status || 'ACTIVE'} />,
    },
    {
      header: 'Actions',
      cell: (s) => (
        <div className="flex items-center gap-1" onClick={(e) => e.stopPropagation()}>
          <Button
            variant="ghost"
            size="sm"
            icon={<Eye className="w-3.5 h-3.5 text-[#D4FF00]" />}
            onClick={() => navigate(`/admin/subjects/${s.id}`)}
          >
            View
          </Button>
          <Button
            variant="ghost"
            size="sm"
            title={cloudDemo ? 'Available during a live demonstration.' : 'Delete eligible subject'}
            disabled={cloudDemo || loading}
            icon={<Trash2 className="w-3.5 h-3.5 text-[#F87171]" />}
            onClick={() => {
              setDeleteError(null);
              setSubjectToDelete(s);
            }}
          />
        </div>
      ),
    },
  ];

  const selectClass =
    'w-full px-3 py-2 text-xs rounded-lg border border-[#2A2E33] bg-[#0F1113] text-[#F5F5F5] focus:outline-none focus:ring-2 focus:ring-[#D4FF00]/25 focus:border-[#D4FF00]/70';

  return (
    <div className="space-y-6">
      <PageHeader
        title="Subject Directory"
        subtitle="Manage academic course offerings, department assignments, faculty allocations, and student enrollments."
        action={
          <Button
            variant="primary"
            size="sm"
            icon={<Plus className="w-4 h-4" />}
            disabled={cloudDemo || loading}
            title={cloudDemo ? 'Available during a live demonstration.' : undefined}
            onClick={openAddModal}
          >
            Add Subject
          </Button>
        }
      />

      {cloudDemo && (
        <CloudDemoBanner compact feature="Subject creation, editing, faculty assignment, and enrollment updates" />
      )}

      <div className="flex flex-col sm:flex-row items-stretch sm:items-center justify-between gap-3">
        <SearchBar value={search} onChange={setSearch} placeholder="Search subject code or name..." />
        <div className="flex flex-wrap items-center gap-2">
          <Filter
            value={deptFilter}
            onChange={setDeptFilter}
            label="All Depts"
            options={deptOptions}
          />
          <Filter
            value={semesterFilter}
            onChange={setSemesterFilter}
            label="All Semesters"
            options={[1, 2, 3, 4, 5, 6, 7, 8].map((sem) => ({ label: `Sem ${sem}`, value: String(sem) }))}
          />
        </div>
      </div>

      {loading ? (
        <div className="py-12 bg-[#17191B] border border-[#303236] rounded-2xl flex justify-center">
          <LoadingSpinner label="Loading Subjects..." size="md" />
        </div>
      ) : error ? (
        <ErrorState
          title="Unable to load data."
          message="Failed to retrieve subject records from server."
          onRetry={() => fetchSubjects(true)}
        />
      ) : filteredData.length === 0 ? (
        <EmptyState
          title="No subjects available."
          description="There are currently no subjects matching your filters."
          actionLabel={!cloudDemo ? 'Add Subject' : undefined}
          onAction={!cloudDemo ? openAddModal : undefined}
        />
      ) : (
        <div className="space-y-3">
          <DataTable
            columns={columns}
            data={paginatedData}
            keyExtractor={(s) => s.id}
            emptyTitle="No subjects available."
            emptyDescription="No subjects available."
          />
          {totalPages > 1 && (
            <div className="flex flex-wrap items-center justify-between gap-2 text-xs text-[#858B92]">
              <span>
                Showing {(safePage - 1) * PAGE_SIZE + 1}–{Math.min(safePage * PAGE_SIZE, filteredData.length)} of {filteredData.length} subjects
              </span>
              <div className="flex items-center gap-2">
                <Button
                  variant="outline"
                  size="sm"
                  icon={<ChevronLeft className="w-3.5 h-3.5" />}
                  disabled={safePage <= 1}
                  onClick={() => setPage((p) => Math.max(1, p - 1))}
                >
                  Prev
                </Button>
                <span className="font-mono text-[#E4E4E7]">
                  {safePage} / {totalPages}
                </span>
                <Button
                  variant="outline"
                  size="sm"
                  icon={<ChevronRight className="w-3.5 h-3.5" />}
                  disabled={safePage >= totalPages}
                  onClick={() => setPage((p) => Math.min(totalPages, p + 1))}
                >
                  Next
                </Button>
              </div>
            </div>
          )}
        </div>
      )}

      {/* Add Subject Modal */}
      <Modal
        isOpen={addOpen}
        onClose={() => !saving && setAddOpen(false)}
        title="Add New Subject"
        subtitle="Create a subject and optionally assign a faculty member."
        maxWidth="lg"
      >
        <form onSubmit={handleCreateSubject} className="space-y-4">
          {formError && (
            <div className="p-3 rounded-lg bg-[#F87171]/10 border border-[#F87171]/35 text-[#F87171] text-xs flex items-start gap-2">
              <AlertCircle className="w-4 h-4 shrink-0 mt-0.5" />
              <span>{formError}</span>
            </div>
          )}

          <div className="grid grid-cols-1 sm:grid-cols-2 gap-3.5">
            <FormInput
              label="Subject Code *"
              value={formData.code}
              onChange={(e) => setFormData({ ...formData, code: e.target.value.toUpperCase() })}
              placeholder="e.g. CS501"
              required
            />
            <FormInput
              label="Subject Name *"
              value={formData.name}
              onChange={(e) => setFormData({ ...formData, name: e.target.value })}
              placeholder="e.g. Operating Systems"
              required
            />
          </div>

          <div className="grid grid-cols-1 sm:grid-cols-2 gap-3.5">
            <div>
              <label className="block text-xs font-medium text-[#A1A1AA] mb-1.5">Department *</label>
              <select
                value={formData.department}
                onChange={(e) => setFormData({ ...formData, department: e.target.value })}
                className={selectClass}
                required
              >
                <option value="">Select department...</option>
                {deptOptions.map((d) => (
                  <option key={d.value} value={d.value}>{d.label}</option>
                ))}
              </select>
            </div>
            <FormInput
              label="Course"
              value={formData.course}
              onChange={(e) => setFormData({ ...formData, course: e.target.value })}
              placeholder="B.Tech"
            />
          </div>

          <div className="grid grid-cols-1 sm:grid-cols-3 gap-3.5">
            <div>
              <label className="block text-xs font-medium text-[#A1A1AA] mb-1.5">Semester *</label>
              <select
                value={formData.semester}
                onChange={(e) => setFormData({ ...formData, semester: e.target.value })}
                className={selectClass}
              >
                {[1, 2, 3, 4, 5, 6, 7, 8].map((n) => (
                  <option key={n} value={String(n)}>Semester {n}</option>
                ))}
              </select>
            </div>
            <FormInput
              label="Section *"
              value={formData.section}
              onChange={(e) => setFormData({ ...formData, section: e.target.value.toUpperCase() })}
              placeholder="A"
              maxLength={4}
              required
            />
            <FormInput
              label="Academic Year"
              value={formData.academicYear}
              onChange={(e) => setFormData({ ...formData, academicYear: e.target.value })}
              placeholder="2026"
            />
          </div>

          <div className="grid grid-cols-1 sm:grid-cols-2 gap-3.5">
            <div>
              <label className="block text-xs font-medium text-[#A1A1AA] mb-1.5">Assign Faculty</label>
              <select
                value={formData.facultyUserId}
                onChange={(e) => setFormData({ ...formData, facultyUserId: e.target.value })}
                className={selectClass}
              >
                <option value="">Unassigned (assign later)</option>
                {facultyList
                  .filter((f) => f.userId && f.status === 'ACTIVE')
                  .map((f) => (
                    <option key={f.id} value={String(f.userId)}>
                      {f.name} ({f.department})
                    </option>
                  ))}
              </select>
            </div>
            <div>
              <label className="block text-xs font-medium text-[#A1A1AA] mb-1.5">Status</label>
              <select
                value={formData.status}
                onChange={(e) => setFormData({ ...formData, status: e.target.value })}
                className={selectClass}
              >
                <option value="ACTIVE">ACTIVE</option>
                <option value="INACTIVE">INACTIVE</option>
              </select>
            </div>
          </div>

          <div className="flex justify-end gap-2 pt-3 border-t border-[#232629]">
            <Button type="button" variant="outline" size="sm" disabled={saving} onClick={() => setAddOpen(false)}>
              Cancel
            </Button>
            <Button type="submit" variant="primary" size="sm" isLoading={saving}>
              Create Subject
            </Button>
          </div>
        </form>
      </Modal>

      {/* Delete Confirmation Dialog */}
      <ConfirmDialog
        isOpen={Boolean(subjectToDelete)}
        onClose={() => {
          if (!deleting) {
            setSubjectToDelete(null);
            setDeleteError(null);
          }
        }}
        onConfirm={handleConfirmDelete}
        title="Delete Subject?"
        message={
          deleteError
            ? deleteError
            : `Permanently delete ${subjectToDelete?.code || ''} - ${subjectToDelete?.name || ''}? Subjects with historical attendance sessions cannot be deleted and should be set to INACTIVE instead.`
        }
        confirmLabel="Delete Subject"
        cancelLabel="Cancel"
        isDanger={true}
        isLoading={deleting}
      />
    </div>
  );
};
