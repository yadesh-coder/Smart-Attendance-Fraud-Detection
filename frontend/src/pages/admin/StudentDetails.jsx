import React, { useState, useEffect } from 'react';
import { useParams, useNavigate } from 'react-router-dom';
import { PageHeader } from '../../components/layout/PageHeader';
import { Card } from '../../components/common/Card';
import { Button } from '../../components/common/Button';
import { Modal } from '../../components/common/Modal';
import { ConfirmDialog } from '../../components/common/ConfirmDialog';
import { CloudDemoBanner, isCloudDemoMode } from '../../components/common/CloudDemoRestrictionCard';
import { StatusBadge } from '../../components/common/StatusBadge';
import { LoadingSpinner } from '../../components/common/LoadingSpinner';
import { ErrorState } from '../../components/common/ErrorState';
import { EmptyState } from '../../components/common/EmptyState';
import { FormInput } from '../../components/forms/FormInput';
import { PasswordInput } from '../../components/forms/PasswordInput';
import { useToast } from '../../context/ToastContext';
import { adminService } from '../../services/adminService';
import {
  ArrowLeft,
  GraduationCap,
  Mail,
  Building,
  BookOpen,
  ShieldCheck,
  Smartphone,
  Camera,
  Edit,
  KeyRound,
  UserCheck,
  UserX,
  Trash2,
  AlertCircle,
  Phone,
} from 'lucide-react';

export const StudentDetails = () => {
  const { id } = useParams();
  const navigate = useNavigate();
  const { addToast } = useToast();
  const cloudDemo = isCloudDemoMode();

  const [loading, setLoading] = useState(true);
  const [error, setError] = useState(false);
  const [student, setStudent] = useState(null);
  const [departments, setDepartments] = useState([]);

  // Device reset state
  const [showResetForm, setShowResetForm] = useState(false);
  const [resetReason, setResetReason] = useState('');
  const [resettingDevice, setResettingDevice] = useState(false);
  const [resetMessage, setResetMessage] = useState(null);
  const [resetError, setResetError] = useState(null);

  // Edit modal state
  const [editOpen, setEditOpen] = useState(false);
  const [editForm, setEditForm] = useState({
    rollNumber: '',
    name: '',
    phone: '',
    department: '',
    course: 'B.Tech',
    semester: '1',
    section: 'A',
    status: 'ACTIVE',
  });
  const [editError, setEditError] = useState(null);
  const [savingEdit, setSavingEdit] = useState(false);

  // Password reset modal state
  const [pwOpen, setPwOpen] = useState(false);
  const [newPassword, setNewPassword] = useState('');
  const [pwError, setPwError] = useState(null);
  const [resettingPw, setResettingPw] = useState(false);

  // Status & delete state
  const [togglingStatus, setTogglingStatus] = useState(false);
  const [deleteOpen, setDeleteOpen] = useState(false);
  const [deleteError, setDeleteError] = useState(null);
  const [deleting, setDeleting] = useState(false);

  const fetchStudent = async () => {
    if (!id) return;
    setLoading(true);
    setError(false);
    try {
      const [data, deptList] = await Promise.all([
        adminService.getStudentById(id),
        adminService.getDepartments(),
      ]);
      setStudent(data);
      setDepartments(deptList || []);
    } catch (err) {
      if (err?.status === 404 || err?.response?.status === 404) {
        setStudent(null);
      } else {
        setError(true);
      }
    } finally {
      setLoading(false);
    }
  };

  useEffect(() => {
    fetchStudent();
  }, [id]);

  const handleAdminResetDevice = async (e) => {
    e.preventDefault();
    if (!student?.id) return;
    const reason = resetReason.trim();
    if (reason.length < 5 || reason.length > 500) {
      setResetError('Enter a reset reason between 5 and 500 characters.');
      return;
    }
    setResettingDevice(true);
    setResetError(null);
    setResetMessage(null);
    try {
      await adminService.resetStudentDevice(student.id, reason);
      setResetMessage('Device binding invalidated. Student must re-enroll their device before attendance.');
      setResetReason('');
      setShowResetForm(false);
      addToast('success', 'Device Reset', 'Student device binding was invalidated.');
      await fetchStudent();
    } catch (err) {
      setResetError(err?.data?.message || err?.message || 'Failed to reset device binding.');
    } finally {
      setResettingDevice(false);
    }
  };

  const openEditModal = () => {
    if (!student) return;
    setEditForm({
      rollNumber: student.rollNumber || '',
      name: student.name || '',
      phone: student.phone || '',
      department: student.department || '',
      course: student.course || 'B.Tech',
      semester: String(student.semester || '1'),
      section: student.section || 'A',
      status: student.status || 'ACTIVE',
    });
    setEditError(null);
    setEditOpen(true);
  };

  const handleSaveEdit = async (e) => {
    e.preventDefault();
    if (!student?.id) return;
    if (!editForm.name.trim() || !editForm.rollNumber.trim() || !editForm.department.trim()) {
      setEditError('Roll number, name, and department are required.');
      return;
    }
    setSavingEdit(true);
    setEditError(null);
    try {
      await adminService.updateStudent(student.id, {
        studentId: editForm.rollNumber.trim(),
        fullName: editForm.name.trim(),
        phone: editForm.phone.trim(),
        department: editForm.department,
        course: editForm.course.trim() || 'B.Tech',
        semester: editForm.semester,
        section: editForm.section.trim().toUpperCase(),
        status: editForm.status,
      });
      addToast('success', 'Student Updated', 'Student profile changes saved.');
      setEditOpen(false);
      await fetchStudent();
    } catch (err) {
      setEditError(err?.data?.message || err?.message || 'Failed to update student profile.');
    } finally {
      setSavingEdit(false);
    }
  };

  const handleToggleStatus = async () => {
    if (!student?.id) return;
    const next = student.status === 'ACTIVE' ? 'INACTIVE' : 'ACTIVE';
    setTogglingStatus(true);
    try {
      await adminService.setStudentStatus(student.id, next);
      addToast('success', 'Account Updated', `Student status changed to ${next}.`);
      await fetchStudent();
    } catch (err) {
      addToast('error', 'Update Failed', err?.data?.message || err?.message || 'Failed to change status.');
    } finally {
      setTogglingStatus(false);
    }
  };

  const handleResetPassword = async (e) => {
    e.preventDefault();
    if (!student?.userId) {
      setPwError('Student user account ID is unavailable.');
      return;
    }
    if (newPassword.length < 10 || newPassword.length > 128) {
      setPwError('Temporary password must be between 10 and 128 characters.');
      return;
    }
    setResettingPw(true);
    setPwError(null);
    try {
      await adminService.resetUserPassword(student.userId, newPassword);
      addToast('success', 'Password Reset', 'Student password updated. They will be required to change it on next login.');
      setNewPassword('');
      setPwOpen(false);
    } catch (err) {
      setPwError(err?.data?.message || err?.message || 'Failed to reset student password.');
    } finally {
      setResettingPw(false);
    }
  };

  const handleConfirmDelete = async () => {
    if (!student?.id) return;
    setDeleting(true);
    setDeleteError(null);
    const res = await adminService.deleteStudent(student.id);
    if (res.success) {
      addToast('success', 'Student Removed', res.message);
      navigate('/admin/students');
    } else {
      setDeleteError(res.message);
      addToast('error', 'Delete Restricted', res.message);
    }
    setDeleting(false);
  };

  if (loading) {
    return (
      <div className="py-12">
        <LoadingSpinner label="Loading Student Profile..." size="lg" />
      </div>
    );
  }

  if (error) {
    return (
      <ErrorState
        title="Unable to load student details"
        message="Failed to retrieve requested student record."
        onRetry={fetchStudent}
      />
    );
  }

  if (!student) {
    return (
      <EmptyState
        title="Student record not found"
        description="No student matching the specified ID exists in the system."
        actionLabel="Back to Student Directory"
        onAction={() => navigate('/admin/students')}
      />
    );
  }

  const enrollmentUnavailable = student.faceRegistered === null || student.deviceRegistered === null;
  const enrollmentStatus = enrollmentUnavailable
    ? 'UNAVAILABLE'
    : student.faceRegistered && student.deviceRegistered
    ? 'COMPLETED'
    : student.faceRegistered || student.deviceRegistered
    ? 'INCOMPLETE'
    : 'PENDING';

  const selectClass =
    'w-full px-3 py-2 text-xs rounded-lg border border-[#2A2E33] bg-[#0F1113] text-[#F5F5F5] focus:outline-none focus:ring-2 focus:ring-[#D4FF00]/25 focus:border-[#D4FF00]/70';

  const deptList = Array.from(
    new Set([...departments.map((d) => d.name).filter(Boolean), student.department].filter(Boolean))
  ).sort();

  return (
    <div className="space-y-6 max-w-3xl">
      <PageHeader
        title={`Student: ${student.name}`}
        subtitle={`Roll Number: ${student.rollNumber}`}
        action={
          <div className="flex flex-wrap items-center gap-2">
            <Button
              variant="outline"
              size="sm"
              icon={<ArrowLeft className="w-4 h-4" />}
              onClick={() => navigate('/admin/students')}
            >
              Back
            </Button>
            {!cloudDemo && (
              <Button
                variant="primary"
                size="sm"
                icon={<Edit className="w-4 h-4" />}
                onClick={openEditModal}
              >
                Edit Student
              </Button>
            )}
          </div>
        }
      />

      {cloudDemo && (
        <CloudDemoBanner compact feature="Student edits, password resets, device resets, and deletion" />
      )}

      <Card title="Student Information" subtitle="Institutional academic profile">
        <div className="grid grid-cols-1 md:grid-cols-2 gap-4 text-xs">
          <div className="flex items-start space-x-3 p-3 rounded-lg bg-[#111315] border border-[#272A2E]">
            <GraduationCap className="w-4 h-4 text-[#D4FF00] mt-0.5 shrink-0" />
            <div className="min-w-0">
              <p className="font-semibold text-[#858B92]">Student ID / Roll Number</p>
              <p className="font-mono text-sm font-bold text-[#F5F5F5] break-all">{student.rollNumber}</p>
            </div>
          </div>

          <div className="flex items-start space-x-3 p-3 rounded-lg bg-[#111315] border border-[#272A2E]">
            <Building className="w-4 h-4 text-[#D4FF00] mt-0.5 shrink-0" />
            <div className="min-w-0">
              <p className="font-semibold text-[#858B92]">Department</p>
              <p className="text-sm font-bold text-[#F5F5F5] break-words">{student.department}</p>
            </div>
          </div>

          <div className="flex items-start space-x-3 p-3 rounded-lg bg-[#111315] border border-[#272A2E]">
            <BookOpen className="w-4 h-4 text-[#D4FF00] mt-0.5 shrink-0" />
            <div>
              <p className="font-semibold text-[#858B92]">Semester & Section</p>
              <p className="text-sm font-bold text-[#F5F5F5]">
                Semester {student.semester} - Section {student.section}
              </p>
            </div>
          </div>

          <div className="flex items-start space-x-3 p-3 rounded-lg bg-[#111315] border border-[#272A2E]">
            <Mail className="w-4 h-4 text-[#D4FF00] mt-0.5 shrink-0" />
            <div className="min-w-0">
              <p className="font-semibold text-[#858B92]">Email Address</p>
              <p className="text-sm font-medium text-[#F5F5F5] break-all">{student.email}</p>
            </div>
          </div>

          {student.phone && (
            <div className="flex items-start space-x-3 p-3 rounded-lg bg-[#111315] border border-[#272A2E]">
              <Phone className="w-4 h-4 text-[#D4FF00] mt-0.5 shrink-0" />
              <div>
                <p className="font-semibold text-[#858B92]">Phone</p>
                <p className="text-sm font-medium text-[#F5F5F5]">{student.phone}</p>
              </div>
            </div>
          )}
        </div>

        <div className="mt-4 pt-4 border-t border-[#232629] grid grid-cols-1 sm:grid-cols-2 gap-3 text-xs">
          <div className="flex items-center justify-between p-3 rounded-lg bg-[#111315] border border-[#272A2E]">
            <span className="font-semibold text-[#A1A1AA]">Enrollment Status:</span>
            {enrollmentUnavailable ? (
              <span className="px-2 py-0.5 rounded text-[10px] font-semibold bg-[#1D2022] text-[#858B92]">Unavailable</span>
            ) : (
              <StatusBadge status={enrollmentStatus} />
            )}
          </div>

          <div className="flex items-center justify-between p-3 rounded-lg bg-[#111315] border border-[#272A2E]">
            <span className="font-semibold text-[#A1A1AA]">Account Status:</span>
            <StatusBadge status={student.status} />
          </div>
        </div>

        <div className="mt-4 pt-4 border-t border-[#232629] flex flex-wrap items-center justify-end gap-2">
          <Button
            variant="outline"
            size="sm"
            disabled={cloudDemo || !student.userId}
            icon={<KeyRound className="w-3.5 h-3.5 text-[#D4FF00]" />}
            onClick={() => {
              setPwError(null);
              setNewPassword('');
              setPwOpen(true);
            }}
          >
            Reset Password
          </Button>
          <Button
            variant="outline"
            size="sm"
            disabled={cloudDemo || togglingStatus}
            icon={student.status === 'ACTIVE' ? <UserX className="w-3.5 h-3.5 text-[#F59E0B]" /> : <UserCheck className="w-3.5 h-3.5 text-[#4ADE80]" />}
            onClick={handleToggleStatus}
          >
            {togglingStatus ? 'Updating...' : student.status === 'ACTIVE' ? 'Deactivate Account' : 'Reactivate Account'}
          </Button>
          <Button
            variant="danger"
            size="sm"
            disabled={cloudDemo}
            icon={<Trash2 className="w-3.5 h-3.5" />}
            onClick={() => {
              setDeleteError(null);
              setDeleteOpen(true);
            }}
          >
            Delete Student
          </Button>
        </div>
      </Card>

      {/* Non-sensitive verification readiness summary */}
      <Card title="Biometric & Device Verification Status" subtitle="High-level security setup flags">
        <div className="grid grid-cols-1 sm:grid-cols-2 gap-4 text-xs">
          <div className="p-3.5 rounded-lg border border-[#272A2E] bg-[#111315] flex items-center justify-between gap-2">
            <div className="flex items-center space-x-2.5">
              <Camera className="w-4 h-4 text-[#D4FF00] shrink-0" />
              <div>
                <p className="font-semibold text-[#F5F5F5]">Facial Enrollment</p>
                <p className="text-[11px] text-[#858B92]">Encrypted Reference Vector</p>
              </div>
            </div>
            {student.faceRegistered === null ? (
              <span className="px-2 py-0.5 rounded text-[10px] font-semibold bg-[#1D2022] text-[#858B92]">Unavailable</span>
            ) : (
              <StatusBadge status={student.faceRegistered ? 'VERIFIED' : 'PENDING'} />
            )}
          </div>

          <div className="p-3.5 rounded-lg border border-[#272A2E] bg-[#111315] flex items-center justify-between gap-2">
            <div className="flex items-center space-x-2.5">
              <Smartphone className="w-4 h-4 text-[#D4FF00] shrink-0" />
              <div>
                <p className="font-semibold text-[#F5F5F5]">Device Fingerprint</p>
                <p className="text-[11px] text-[#858B92]">
                  {student.deviceEnrollmentStatus === 'RESET_REQUIRED' ? 'Reset Required (Re-enroll)' : 'Bound Hardware Hash'}
                </p>
              </div>
            </div>
            {student.deviceRegistered === null ? (
              <span className="px-2 py-0.5 rounded text-[10px] font-semibold bg-[#1D2022] text-[#858B92]">Unavailable</span>
            ) : (
              <StatusBadge status={student.deviceRegistered ? 'VERIFIED' : student.deviceEnrollmentStatus === 'RESET_REQUIRED' ? 'RESET_REQUIRED' : 'PENDING'} />
            )}
          </div>
        </div>

        {/* Admin-only Device Reset Control */}
        <div className="mt-4 pt-4 border-t border-[#232629] space-y-3 text-xs">
          {resetMessage && (
            <div className="p-3 rounded-lg bg-[#4ADE80]/10 border border-[#4ADE80]/30 text-[#4ADE80]">
              {resetMessage}
            </div>
          )}
          {resetError && (
            <div className="p-3 rounded-lg bg-[#F87171]/10 border border-[#F87171]/35 text-[#F87171]">
              {resetError}
            </div>
          )}
          {!showResetForm ? (
            <div className="flex justify-end">
              <Button
                variant="outline"
                size="sm"
                disabled={cloudDemo}
                onClick={() => {
                  setResetError(null);
                  setResetMessage(null);
                  setShowResetForm(true);
                }}
              >
                Reset Device Binding
              </Button>
            </div>
          ) : (
            <form onSubmit={handleAdminResetDevice} className="p-3.5 rounded-lg bg-[#111315] border border-[#272A2E] space-y-3">
              <div className="flex items-center space-x-2 text-[#F5F5F5] font-semibold">
                <ShieldCheck className="w-4 h-4 text-[#D4FF00]" />
                <span>Confirm Administrator Device Reset</span>
              </div>
              <textarea
                rows={2}
                maxLength={500}
                value={resetReason}
                onChange={(e) => setResetReason(e.target.value)}
                placeholder="Reason for invalidating the student's current device binding (5–500 characters)"
                className="w-full rounded-lg border border-[#2A2E33] bg-[#0F1113] px-3 py-2 text-xs text-[#F5F5F5] focus:outline-none focus:border-[#D4FF00]"
                required
              />
              <div className="flex items-center justify-end space-x-2">
                <Button
                  type="button"
                  variant="outline"
                  size="sm"
                  disabled={resettingDevice}
                  onClick={() => {
                    setShowResetForm(false);
                    setResetError(null);
                  }}
                >
                  Cancel
                </Button>
                <Button type="submit" variant="primary" size="sm" isLoading={resettingDevice}>
                  Confirm Reset
                </Button>
              </div>
            </form>
          )}
        </div>
      </Card>

      {/* Edit Student Modal */}
      <Modal
        isOpen={editOpen}
        onClose={() => !savingEdit && setEditOpen(false)}
        title="Edit Student Record"
        subtitle={`Updating ${student.rollNumber}`}
        maxWidth="lg"
      >
        <form onSubmit={handleSaveEdit} className="space-y-4">
          {editError && (
            <div className="p-3 rounded-lg bg-[#F87171]/10 border border-[#F87171]/35 text-[#F87171] text-xs flex items-start gap-2">
              <AlertCircle className="w-4 h-4 shrink-0 mt-0.5" />
              <span>{editError}</span>
            </div>
          )}
          <div className="grid grid-cols-1 sm:grid-cols-2 gap-3.5">
            <FormInput
              label="Student ID / Roll Number *"
              value={editForm.rollNumber}
              onChange={(e) => setEditForm({ ...editForm, rollNumber: e.target.value })}
              required
            />
            <FormInput
              label="Full Name *"
              value={editForm.name}
              onChange={(e) => setEditForm({ ...editForm, name: e.target.value })}
              required
            />
          </div>
          <div className="grid grid-cols-1 sm:grid-cols-2 gap-3.5">
            <div>
              <label className="block text-xs font-medium text-[#A1A1AA] mb-1.5">Department *</label>
              <select
                value={editForm.department}
                onChange={(e) => setEditForm({ ...editForm, department: e.target.value })}
                className={selectClass}
                required
              >
                {deptList.map((d) => (
                  <option key={d} value={d}>{d}</option>
                ))}
              </select>
            </div>
            <FormInput
              label="Course"
              value={editForm.course}
              onChange={(e) => setEditForm({ ...editForm, course: e.target.value })}
            />
          </div>
          <div className="grid grid-cols-1 sm:grid-cols-3 gap-3.5">
            <div>
              <label className="block text-xs font-medium text-[#A1A1AA] mb-1.5">Semester (1–8)</label>
              <select
                value={editForm.semester}
                onChange={(e) => setEditForm({ ...editForm, semester: e.target.value })}
                className={selectClass}
              >
                {[1, 2, 3, 4, 5, 6, 7, 8].map((n) => (
                  <option key={n} value={String(n)}>Semester {n}</option>
                ))}
              </select>
            </div>
            <FormInput
              label="Section"
              value={editForm.section}
              onChange={(e) => setEditForm({ ...editForm, section: e.target.value.toUpperCase() })}
              maxLength={4}
              required
            />
            <div>
              <label className="block text-xs font-medium text-[#A1A1AA] mb-1.5">Status</label>
              <select
                value={editForm.status}
                onChange={(e) => setEditForm({ ...editForm, status: e.target.value })}
                className={selectClass}
              >
                <option value="ACTIVE">ACTIVE</option>
                <option value="INACTIVE">INACTIVE</option>
              </select>
            </div>
          </div>
          <FormInput
            label="Phone"
            value={editForm.phone}
            onChange={(e) => setEditForm({ ...editForm, phone: e.target.value })}
          />
          <div className="flex justify-end gap-2 pt-3 border-t border-[#232629]">
            <Button type="button" variant="outline" size="sm" disabled={savingEdit} onClick={() => setEditOpen(false)}>
              Cancel
            </Button>
            <Button type="submit" variant="primary" size="sm" isLoading={savingEdit}>
              Save Changes
            </Button>
          </div>
        </form>
      </Modal>

      {/* Reset Password Modal */}
      <Modal
        isOpen={pwOpen}
        onClose={() => !resettingPw && setPwOpen(false)}
        title="Reset Student Password"
        subtitle={`Sets a temporary password for ${student.email}. Must change on next login.`}
        maxWidth="sm"
      >
        <form onSubmit={handleResetPassword} className="space-y-4">
          {pwError && (
            <div className="p-3 rounded-lg bg-[#F87171]/10 border border-[#F87171]/35 text-[#F87171] text-xs">
              {pwError}
            </div>
          )}
          <PasswordInput
            label="New Temporary Password (min 10 characters) *"
            value={newPassword}
            onChange={(e) => setNewPassword(e.target.value)}
            placeholder="Minimum 10 characters"
            required
          />
          <div className="flex justify-end gap-2 pt-2 border-t border-[#232629]">
            <Button type="button" variant="outline" size="sm" disabled={resettingPw} onClick={() => setPwOpen(false)}>
              Cancel
            </Button>
            <Button type="submit" variant="primary" size="sm" isLoading={resettingPw}>
              Reset Password
            </Button>
          </div>
        </form>
      </Modal>

      {/* Delete Student Confirmation */}
      <ConfirmDialog
        isOpen={deleteOpen}
        onClose={() => {
          if (!deleting) {
            setDeleteOpen(false);
            setDeleteError(null);
          }
        }}
        onConfirm={handleConfirmDelete}
        title="Delete Student Record?"
        message={
          deleteError
            ? deleteError
            : `Permanently delete ${student.name} (${student.rollNumber})? Students with historical attendance or fraud records cannot be deleted and should be deactivated instead.`
        }
        confirmLabel="Delete Student"
        cancelLabel="Cancel"
        isDanger={true}
        isLoading={deleting}
      />
    </div>
  );
};
