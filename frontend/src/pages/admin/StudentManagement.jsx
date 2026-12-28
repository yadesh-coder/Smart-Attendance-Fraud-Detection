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
import { PasswordInput } from '../../components/forms/PasswordInput';
import { useToast } from '../../context/ToastContext';
import { adminService } from '../../services/adminService';
import {
  COLLEGE_EMAIL_LABEL,
  COLLEGE_EMAIL_PLACEHOLDER,
  validateCollegeEmail,
} from '../../utils/emailValidation';
import {
  Eye,
  Edit,
  Trash2,
  UserPlus,
  UserCheck,
  UserX,
  AlertCircle,
  ChevronLeft,
  ChevronRight,
} from 'lucide-react';

const PAGE_SIZE = 10;

const emptyForm = (defaultDept = '') => ({
  rollNumber: '',
  name: '',
  email: '',
  password: '',
  phone: '',
  department: defaultDept,
  course: 'B.Tech',
  semester: '1',
  section: 'A',
  status: 'ACTIVE',
});

export const StudentManagement = () => {
  const navigate = useNavigate();
  const { addToast } = useToast();
  const cloudDemo = isCloudDemoMode();

  const [search, setSearch] = useState('');
  const [deptFilter, setDeptFilter] = useState('');
  const [semesterFilter, setSemesterFilter] = useState('');
  const [sectionFilter, setSectionFilter] = useState('');
  const [enrollmentStatusFilter, setEnrollmentStatusFilter] = useState('');
  const [accountStatusFilter, setAccountStatusFilter] = useState('');
  const [page, setPage] = useState(1);

  const [loading, setLoading] = useState(true);
  const [error, setError] = useState(false);
  const [students, setStudents] = useState([]);
  const [departments, setDepartments] = useState([]);

  // Add / Edit modal state
  const [formOpen, setFormOpen] = useState(false);
  const [editingStudent, setEditingStudent] = useState(null);
  const [formData, setFormData] = useState(emptyForm());
  const [formError, setFormError] = useState(null);
  const [saving, setSaving] = useState(false);

  // Status / Delete state
  const [statusBusyId, setStatusBusyId] = useState(null);
  const [studentToDelete, setStudentToDelete] = useState(null);
  const [deleteError, setDeleteError] = useState(null);
  const [deleting, setDeleting] = useState(false);

  const fetchStudents = async (forceRefresh = false) => {
    setLoading(true);
    setError(false);
    try {
      const [stuRes, deptRes] = await Promise.all([
        adminService.getStudentList({ forceRefresh }),
        adminService.getDepartments({ forceRefresh }),
      ]);
      setStudents(stuRes || []);
      setDepartments(deptRes || []);
    } catch {
      setError(true);
    } finally {
      setLoading(false);
    }
  };

  useEffect(() => {
    fetchStudents();
  }, []);

  useEffect(() => {
    setPage(1);
  }, [search, deptFilter, semesterFilter, sectionFilter, enrollmentStatusFilter, accountStatusFilter]);

  const deptOptions = useMemo(() => {
    const names = new Set();
    departments.forEach((d) => {
      if (d.name) names.add(d.name);
    });
    students.forEach((s) => {
      if (s.department) names.add(s.department);
    });
    return Array.from(names).sort().map((n) => ({ label: n, value: n }));
  }, [departments, students]);

  const filteredData = useMemo(() => {
    return students.filter((item) => {
      const nameStr = (item.name || '').toLowerCase();
      const rollStr = (item.rollNumber || '').toLowerCase();
      const emailStr = (item.email || '').toLowerCase();
      const deptStr = item.department || '';

      const matchesSearch =
        !search ||
        nameStr.includes(search.toLowerCase()) ||
        rollStr.includes(search.toLowerCase()) ||
        emailStr.includes(search.toLowerCase());

      const matchesDept = !deptFilter || deptStr === deptFilter;
      const matchesSem = !semesterFilter || String(item.semester) === semesterFilter;
      const matchesSec = !sectionFilter || String(item.section).toUpperCase() === sectionFilter;
      const matchesAccStatus = !accountStatusFilter || item.status === accountStatusFilter;

      const enrollmentStatus =
        item.faceRegistered === null || item.deviceRegistered === null
          ? 'UNAVAILABLE'
          : item.faceRegistered && item.deviceRegistered
          ? 'COMPLETED'
          : item.faceRegistered || item.deviceRegistered
          ? 'INCOMPLETE'
          : 'PENDING';
      const matchesEnrollment = !enrollmentStatusFilter || enrollmentStatus === enrollmentStatusFilter;

      return matchesSearch && matchesDept && matchesSem && matchesSec && matchesAccStatus && matchesEnrollment;
    });
  }, [students, search, deptFilter, semesterFilter, sectionFilter, enrollmentStatusFilter, accountStatusFilter]);

  const totalPages = Math.max(1, Math.ceil(filteredData.length / PAGE_SIZE));
  const safePage = Math.min(page, totalPages);
  const paginatedData = filteredData.slice((safePage - 1) * PAGE_SIZE, safePage * PAGE_SIZE);

  const openAddModal = () => {
    setEditingStudent(null);
    const defaultDept = departments[0]?.name || departments[0]?.code || '';
    setFormData(emptyForm(defaultDept));
    setFormError(null);
    setFormOpen(true);
  };

  const openEditModal = (student) => {
    setEditingStudent(student);
    setFormData({
      rollNumber: student.rollNumber || '',
      name: student.name || '',
      email: student.email || '',
      password: '',
      phone: student.phone || '',
      department: student.department || '',
      course: student.course || 'B.Tech',
      semester: String(student.semester || '1'),
      section: student.section || 'A',
      status: student.status || 'ACTIVE',
    });
    setFormError(null);
    setFormOpen(true);
  };

  const handleSaveStudent = async (e) => {
    e.preventDefault();
    setFormError(null);

    if (!formData.rollNumber.trim()) {
      setFormError('Student ID / Roll Number is required.');
      return;
    }
    if (!formData.name.trim()) {
      setFormError('Full Name is required.');
      return;
    }
    if (!formData.department.trim()) {
      setFormError('Please select a department.');
      return;
    }
    if (!formData.section.trim()) {
      setFormError('Section is required (e.g. A, B, C).');
      return;
    }
    if (!editingStudent) {
      const emailCheck = validateCollegeEmail(formData.email);
      if (!emailCheck.valid) {
        setFormError(emailCheck.error);
        return;
      }
      if (!formData.password || formData.password.length < 6) {
        setFormError('Initial password must be at least 6 characters.');
        return;
      }
    }

    setSaving(true);
    try {
      if (editingStudent) {
        await adminService.updateStudent(editingStudent.id, {
          studentId: formData.rollNumber.trim(),
          fullName: formData.name.trim(),
          department: formData.department,
          course: formData.course.trim() || 'B.Tech',
          semester: formData.semester,
          section: formData.section.trim().toUpperCase(),
          phone: formData.phone.trim(),
          status: formData.status,
        });
        addToast('success', 'Student Updated', `Updated ${formData.name.trim()} successfully.`);
      } else {
        await adminService.addStudent({
          studentId: formData.rollNumber.trim(),
          fullName: formData.name.trim(),
          email: formData.email.trim().toLowerCase(),
          password: formData.password,
          department: formData.department,
          course: formData.course.trim() || 'B.Tech',
          semester: formData.semester,
          section: formData.section.trim().toUpperCase(),
          phone: formData.phone.trim(),
          status: formData.status,
        });
        addToast('success', 'Student Created', `Provisioned account for ${formData.name.trim()}.`);
      }
      setFormOpen(false);
      await fetchStudents(true);
    } catch (err) {
      setFormError(err?.data?.message || err?.message || 'Failed to save student record.');
    } finally {
      setSaving(false);
    }
  };

  const handleToggleStatus = async (student) => {
    const nextStatus = student.status === 'ACTIVE' ? 'INACTIVE' : 'ACTIVE';
    setStatusBusyId(student.id);
    try {
      await adminService.setStudentStatus(student.id, nextStatus);
      addToast('success', 'Status Updated', `${student.name} set to ${nextStatus}.`);
      await fetchStudents(true);
    } catch (err) {
      addToast('error', 'Update Failed', err?.data?.message || err?.message || 'Unable to update student status.');
    } finally {
      setStatusBusyId(null);
    }
  };

  const handleConfirmDelete = async () => {
    if (!studentToDelete) return;
    setDeleting(true);
    setDeleteError(null);
    const res = await adminService.deleteStudent(studentToDelete.id);
    if (res.success) {
      addToast('success', 'Student Removed', res.message);
      setStudentToDelete(null);
      await fetchStudents(true);
    } else {
      setDeleteError(res.message);
      addToast('error', 'Delete Restricted', res.message);
    }
    setDeleting(false);
  };

  const columns = [
    {
      header: 'Student ID / Roll',
      accessorKey: 'rollNumber',
      cell: (s) => <span className="font-mono text-xs font-semibold text-[#E4E4E7]">{s.rollNumber}</span>,
    },
    {
      header: 'Name',
      accessorKey: 'name',
      cell: (s) => (
        <div className="min-w-0">
          <p className="font-semibold text-[#F5F5F5] truncate">{s.name}</p>
          <p className="text-[11px] text-[#858B92] truncate sm:hidden">{s.email}</p>
        </div>
      ),
    },
    {
      header: 'Email',
      accessorKey: 'email',
      className: 'hidden md:table-cell',
    },
    {
      header: 'Department',
      accessorKey: 'department',
    },
    {
      header: 'Sem / Sec',
      cell: (s) => <span className="whitespace-nowrap">Sem {s.semester} · {s.section}</span>,
    },
    {
      header: 'Enrollment',
      cell: (s) => {
        if (s.faceRegistered === null || s.deviceRegistered === null) {
          return <span className="px-2 py-0.5 rounded text-[10px] font-semibold bg-[#1D2022] text-[#858B92] border border-[#272A2E]">Unavailable</span>;
        }
        const status = s.faceRegistered && s.deviceRegistered ? 'COMPLETED' : s.faceRegistered || s.deviceRegistered ? 'INCOMPLETE' : 'PENDING';
        return <StatusBadge status={status} />;
      },
    },
    {
      header: 'Status',
      cell: (s) => <StatusBadge status={s.status} />,
    },
    {
      header: 'Actions',
      cell: (s) => (
        <div className="flex items-center gap-1" onClick={(e) => e.stopPropagation()}>
          <Button
            variant="ghost"
            size="sm"
            icon={<Eye className="w-3.5 h-3.5 text-[#D4FF00]" />}
            onClick={() => navigate(`/admin/students/${s.id}`)}
          >
            View
          </Button>
          <Button
            variant="ghost"
            size="sm"
            title={cloudDemo ? 'Available during a live demonstration.' : 'Edit student'}
            disabled={cloudDemo || loading}
            icon={<Edit className="w-3.5 h-3.5" />}
            onClick={() => openEditModal(s)}
          />
          <Button
            variant="ghost"
            size="sm"
            title={cloudDemo ? 'Available during a live demonstration.' : s.status === 'ACTIVE' ? 'Deactivate student' : 'Reactivate student'}
            disabled={cloudDemo || statusBusyId === s.id}
            icon={s.status === 'ACTIVE' ? <UserX className="w-3.5 h-3.5 text-[#F59E0B]" /> : <UserCheck className="w-3.5 h-3.5 text-[#4ADE80]" />}
            onClick={() => handleToggleStatus(s)}
          />
          <Button
            variant="ghost"
            size="sm"
            title={cloudDemo ? 'Available during a live demonstration.' : 'Delete eligible student'}
            disabled={cloudDemo || loading}
            icon={<Trash2 className="w-3.5 h-3.5 text-[#F87171]" />}
            onClick={() => {
              setDeleteError(null);
              setStudentToDelete(s);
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
        title="Student Directory"
        subtitle="Institutional student roster, account lifecycle, and verification enrollment status."
        action={
          <Button
            variant="primary"
            size="sm"
            icon={<UserPlus className="w-4 h-4" />}
            disabled={cloudDemo || loading}
            title={cloudDemo ? 'Available during a live demonstration.' : undefined}
            onClick={openAddModal}
          >
            Add Student
          </Button>
        }
      />

      {cloudDemo && (
        <CloudDemoBanner compact feature="Student creation, editing, status changes, and removal" />
      )}

      {/* Multi-filter row */}
      <div className="space-y-3">
        <SearchBar value={search} onChange={setSearch} placeholder="Search student by Roll Number, Name, or Email..." />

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
            options={[1, 2, 3, 4, 5, 6, 7, 8].map((n) => ({ label: `Sem ${n}`, value: String(n) }))}
          />
          <Filter
            value={sectionFilter}
            onChange={setSectionFilter}
            label="All Sections"
            options={[
              { label: 'Section A', value: 'A' },
              { label: 'Section B', value: 'B' },
              { label: 'Section C', value: 'C' },
            ]}
          />
          <Filter
            value={enrollmentStatusFilter}
            onChange={setEnrollmentStatusFilter}
            label="All Enrollment"
            options={[
              { label: 'Completed', value: 'COMPLETED' },
              { label: 'Incomplete', value: 'INCOMPLETE' },
              { label: 'Pending', value: 'PENDING' },
            ]}
          />
          <Filter
            value={accountStatusFilter}
            onChange={setAccountStatusFilter}
            label="All Status"
            options={[
              { label: 'Active', value: 'ACTIVE' },
              { label: 'Inactive', value: 'INACTIVE' },
            ]}
          />
        </div>
      </div>

      {loading ? (
        <div className="py-12 bg-[#17191B] border border-[#303236] rounded-2xl flex justify-center">
          <LoadingSpinner label="Loading Students..." size="md" />
        </div>
      ) : error ? (
        <ErrorState
          title="Unable to load data."
          message="System failed to load student directory records."
          onRetry={() => fetchStudents(true)}
        />
      ) : filteredData.length === 0 ? (
        <EmptyState
          title="No students available."
          description="No student records match your current filters."
          actionLabel={!cloudDemo ? 'Add Student' : undefined}
          onAction={!cloudDemo ? openAddModal : undefined}
        />
      ) : (
        <div className="space-y-3">
          <DataTable
            columns={columns}
            data={paginatedData}
            keyExtractor={(s) => s.id}
            emptyTitle="No students available."
            emptyDescription="No student records found."
          />
          {totalPages > 1 && (
            <div className="flex flex-wrap items-center justify-between gap-2 text-xs text-[#858B92]">
              <span>
                Showing {(safePage - 1) * PAGE_SIZE + 1}–{Math.min(safePage * PAGE_SIZE, filteredData.length)} of {filteredData.length} students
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

      {/* Add / Edit Student Modal */}
      <Modal
        isOpen={formOpen}
        onClose={() => !saving && setFormOpen(false)}
        title={editingStudent ? 'Edit Student Record' : 'Add New Student'}
        subtitle={editingStudent ? `Updating ${editingStudent.rollNumber}` : 'Create a persistent student account with @college.edu email.'}
        maxWidth="lg"
      >
        <form onSubmit={handleSaveStudent} className="space-y-4">
          {formError && (
            <div className="p-3 rounded-lg bg-[#F87171]/10 border border-[#F87171]/35 text-[#F87171] text-xs flex items-start gap-2">
              <AlertCircle className="w-4 h-4 shrink-0 mt-0.5" />
              <span>{formError}</span>
            </div>
          )}

          <div className="grid grid-cols-1 sm:grid-cols-2 gap-3.5">
            <FormInput
              label="Student ID / Roll Number *"
              value={formData.rollNumber}
              onChange={(e) => setFormData({ ...formData, rollNumber: e.target.value })}
              placeholder="e.g. CS2026001"
              required
            />
            <FormInput
              label="Full Name *"
              value={formData.name}
              onChange={(e) => setFormData({ ...formData, name: e.target.value })}
              placeholder="e.g. Priya Sharma"
              required
            />
          </div>

          {!editingStudent && (
            <div className="grid grid-cols-1 sm:grid-cols-2 gap-3.5">
              <FormInput
                label={`${COLLEGE_EMAIL_LABEL} *`}
                type="email"
                value={formData.email}
                onChange={(e) => setFormData({ ...formData, email: e.target.value })}
                placeholder={COLLEGE_EMAIL_PLACEHOLDER}
                required
              />
              <PasswordInput
                label="Initial Password *"
                value={formData.password}
                onChange={(e) => setFormData({ ...formData, password: e.target.value })}
                placeholder="Minimum 6 characters"
                required
              />
            </div>
          )}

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
                  <option key={d.value} value={d.value}>
                    {d.label}
                  </option>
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
              <label className="block text-xs font-medium text-[#A1A1AA] mb-1.5">Semester (1–8) *</label>
              <select
                value={formData.semester}
                onChange={(e) => setFormData({ ...formData, semester: e.target.value })}
                className={selectClass}
              >
                {[1, 2, 3, 4, 5, 6, 7, 8].map((n) => (
                  <option key={n} value={String(n)}>
                    Semester {n}
                  </option>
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

          <FormInput
            label="Phone Number"
            value={formData.phone}
            onChange={(e) => setFormData({ ...formData, phone: e.target.value })}
            placeholder="Optional contact number"
          />

          <div className="flex justify-end gap-2 pt-3 border-t border-[#232629]">
            <Button type="button" variant="outline" size="sm" disabled={saving} onClick={() => setFormOpen(false)}>
              Cancel
            </Button>
            <Button type="submit" variant="primary" size="sm" isLoading={saving}>
              {editingStudent ? 'Save Changes' : 'Create Student'}
            </Button>
          </div>
        </form>
      </Modal>

      {/* Delete Confirmation Dialog */}
      <ConfirmDialog
        isOpen={Boolean(studentToDelete)}
        onClose={() => {
          if (!deleting) {
            setStudentToDelete(null);
            setDeleteError(null);
          }
        }}
        onConfirm={handleConfirmDelete}
        title="Delete Student Record?"
        message={
          deleteError
            ? deleteError
            : `Permanently delete ${studentToDelete?.name || 'this student'} (${studentToDelete?.rollNumber || ''})? Students with historical attendance or fraud records cannot be deleted and should be deactivated instead.`
        }
        confirmLabel="Delete Student"
        cancelLabel="Cancel"
        isDanger={true}
        isLoading={deleting}
      />
    </div>
  );
};
