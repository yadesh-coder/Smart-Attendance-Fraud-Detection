import React, { useState, useEffect, useMemo } from 'react';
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
import { useToast } from '../../context/ToastContext';
import { adminService } from '../../services/adminService';
import {
  ArrowLeft,
  BookOpen,
  Building,
  Calendar,
  UserCheck,
  Layers,
  Edit,
  Trash2,
  UserPlus,
  UserMinus,
  AlertCircle,
} from 'lucide-react';

export const SubjectDetails = () => {
  const { id } = useParams();
  const navigate = useNavigate();
  const { addToast } = useToast();
  const cloudDemo = isCloudDemoMode();

  const [loading, setLoading] = useState(true);
  const [error, setError] = useState(false);
  const [subject, setSubject] = useState(null);
  const [departments, setDepartments] = useState([]);
  const [facultyList, setFacultyList] = useState([]);
  const [allStudents, setAllStudents] = useState([]);
  const [enrollments, setEnrollments] = useState([]);

  // Faculty assignment
  const [selectedFacultyUserId, setSelectedFacultyUserId] = useState('');
  const [assigningFaculty, setAssigningFaculty] = useState(false);

  // Enrollment
  const [selectedStudentUserId, setSelectedStudentUserId] = useState('');
  const [enrolling, setEnrolling] = useState(false);
  const [removingStudentId, setRemovingStudentId] = useState(null);

  // Edit modal
  const [editOpen, setEditOpen] = useState(false);
  const [editForm, setEditForm] = useState({
    code: '',
    name: '',
    department: '',
    course: 'B.Tech',
    academicYear: '',
    semester: '1',
    section: 'A',
    status: 'ACTIVE',
  });
  const [editError, setEditError] = useState(null);
  const [savingEdit, setSavingEdit] = useState(false);

  // Delete confirmation
  const [deleteOpen, setDeleteOpen] = useState(false);
  const [deleteError, setDeleteError] = useState(null);
  const [deleting, setDeleting] = useState(false);

  const fetchAll = async () => {
    if (!id) return;
    setLoading(true);
    setError(false);
    try {
      const [sub, deptList, facList, stuList] = await Promise.all([
        adminService.getSubjectById(id),
        adminService.getDepartments(),
        adminService.getFacultyList(),
        adminService.getStudentList(),
      ]);
      setSubject(sub);
      setDepartments(deptList || []);
      setFacultyList(facList || []);
      setAllStudents(stuList || []);
      setSelectedFacultyUserId(sub?.facultyUserId ? String(sub.facultyUserId) : '');
      if (sub) {
        try {
          const enr = await adminService.listSubjectEnrollments(sub.id);
          setEnrollments(enr || []);
        } catch {
          setEnrollments([]);
        }
      }
    } catch {
      setError(true);
    } finally {
      setLoading(false);
    }
  };

  useEffect(() => {
    fetchAll();
  }, [id]);

  const enrolledUserIds = useMemo(() => {
    return new Set(
      enrollments.map((e) => String(e.studentUserId ?? e.student_user_id ?? e.userId ?? ''))
    );
  }, [enrollments]);

  const availableStudentsToEnroll = useMemo(() => {
    return allStudents.filter(
      (s) => s.userId && s.status === 'ACTIVE' && !enrolledUserIds.has(String(s.userId))
    );
  }, [allStudents, enrolledUserIds]);

  const deptList = useMemo(() => {
    const byCode = new Map();
    departments.forEach((d) => {
      const value = (d.code || d.name || '').trim();
      if (!value) return;
      const label = d.code && d.name && d.code !== d.name ? `${d.code} — ${d.name}` : value;
      byCode.set(value.toUpperCase(), { label, value });
    });
    if (subject?.department) {
      const value = String(subject.department).trim();
      const key = value.toUpperCase();
      if (!byCode.has(key)) {
        byCode.set(key, { label: value, value });
      }
    }
    return Array.from(byCode.values()).sort((a, b) => a.label.localeCompare(b.label));
  }, [departments, subject?.department]);

  const openEditModal = () => {
    if (!subject) return;
    setEditForm({
      code: subject.code || '',
      name: subject.name || '',
      department: subject.department || '',
      course: subject.course || 'B.Tech',
      academicYear: subject.academicYear || String(new Date().getFullYear()),
      semester: String(subject.semester || '1'),
      section: subject.section || 'A',
      status: subject.status || 'ACTIVE',
    });
    setEditError(null);
    setEditOpen(true);
  };

  const handleSaveEdit = async (e) => {
    e.preventDefault();
    if (!subject?.id) return;
    setEditError(null);
    setSavingEdit(true);
    try {
      await adminService.updateSubject(subject.id, {
        subjectCode: editForm.code.trim().toUpperCase(),
        subjectName: editForm.name.trim(),
        department: editForm.department,
        course: editForm.course.trim() || 'B.Tech',
        academicYear: editForm.academicYear.trim(),
        semester: editForm.semester,
        section: editForm.section.trim().toUpperCase(),
        status: editForm.status,
      });
      addToast('success', 'Subject Updated', 'Subject details saved.');
      setEditOpen(false);
      await fetchAll();
    } catch (err) {
      setEditError(err?.data?.message || err?.message || 'Failed to update subject.');
    } finally {
      setSavingEdit(false);
    }
  };

  const handleAssignFaculty = async () => {
    if (!subject?.id || !selectedFacultyUserId) return;
    setAssigningFaculty(true);
    try {
      await adminService.assignFacultyToSubject(subject.id, Number(selectedFacultyUserId));
      addToast('success', 'Faculty Assigned', 'Subject faculty allocation updated.');
      await fetchAll();
    } catch (err) {
      addToast('error', 'Assignment Failed', err?.data?.message || err?.message || 'Failed to assign faculty.');
    } finally {
      setAssigningFaculty(false);
    }
  };

  const handleEnrollStudent = async () => {
    if (!subject?.id || !selectedStudentUserId) return;
    setEnrolling(true);
    try {
      await adminService.enrollStudentInSubject(subject.id, Number(selectedStudentUserId));
      addToast('success', 'Student Enrolled', 'Student added to subject roster.');
      setSelectedStudentUserId('');
      await fetchAll();
    } catch (err) {
      addToast('error', 'Enrollment Failed', err?.data?.message || err?.message || 'Failed to enroll student.');
    } finally {
      setEnrolling(false);
    }
  };

  const handleUnenrollStudent = async (studentUserId) => {
    if (!subject?.id || !studentUserId) return;
    setRemovingStudentId(studentUserId);
    try {
      await adminService.unenrollStudentFromSubject(subject.id, studentUserId);
      addToast('success', 'Enrollment Removed', 'Student removed from subject roster.');
      await fetchAll();
    } catch (err) {
      addToast('error', 'Removal Failed', err?.data?.message || err?.message || 'Failed to remove student.');
    } finally {
      setRemovingStudentId(null);
    }
  };

  const handleConfirmDelete = async () => {
    if (!subject?.id) return;
    setDeleting(true);
    setDeleteError(null);
    const res = await adminService.deleteSubject(subject.id);
    if (res.success) {
      addToast('success', 'Subject Deleted', res.message);
      navigate('/admin/subjects');
    } else {
      setDeleteError(res.message);
      addToast('error', 'Delete Restricted', res.message);
    }
    setDeleting(false);
  };

  if (loading) {
    return (
      <div className="py-12">
        <LoadingSpinner label="Loading Subject Details..." size="lg" />
      </div>
    );
  }

  if (error) {
    return (
      <ErrorState
        title="Unable to load subject details"
        message="System failed to load the requested subject catalog entry."
        onRetry={fetchAll}
      />
    );
  }

  if (!subject) {
    return (
      <EmptyState
        title="Subject record not found"
        description="No subject matching the specified ID exists in the catalog."
        actionLabel="Back to Subject Directory"
        onAction={() => navigate('/admin/subjects')}
      />
    );
  }

  const selectClass =
    'w-full px-3 py-2 text-xs rounded-lg border border-[#2A2E33] bg-[#0F1113] text-[#F5F5F5] focus:outline-none focus:ring-2 focus:ring-[#D4FF00]/25 focus:border-[#D4FF00]/70';

  return (
    <div className="space-y-6 max-w-3xl">
      <PageHeader
        title={`Subject: ${subject.name}`}
        subtitle={`Course Code: ${subject.code}`}
        action={
          <div className="flex flex-wrap items-center gap-2">
            <Button
              variant="outline"
              size="sm"
              icon={<ArrowLeft className="w-4 h-4" />}
              onClick={() => navigate('/admin/subjects')}
            >
              Back
            </Button>
            {!cloudDemo && (
              <>
                <Button
                  variant="primary"
                  size="sm"
                  icon={<Edit className="w-4 h-4" />}
                  onClick={openEditModal}
                >
                  Edit Subject
                </Button>
                <Button
                  variant="danger"
                  size="sm"
                  icon={<Trash2 className="w-4 h-4" />}
                  onClick={() => {
                    setDeleteError(null);
                    setDeleteOpen(true);
                  }}
                >
                  Delete
                </Button>
              </>
            )}
          </div>
        }
      />

      {cloudDemo && (
        <CloudDemoBanner compact feature="Subject edits, faculty assignment, and enrollment management" />
      )}

      <Card title="Course Information" subtitle="Curriculum details & department catalog information">
        <div className="grid grid-cols-1 md:grid-cols-2 gap-4 text-xs">
          <div className="flex items-start space-x-3 p-3 rounded-lg bg-[#111315] border border-[#272A2E]">
            <BookOpen className="w-4 h-4 text-[#D4FF00] mt-0.5 shrink-0" />
            <div>
              <p className="font-semibold text-[#858B92]">Subject Code</p>
              <p className="font-mono text-sm font-bold text-[#F5F5F5]">{subject.code}</p>
            </div>
          </div>

          <div className="flex items-start space-x-3 p-3 rounded-lg bg-[#111315] border border-[#272A2E]">
            <Building className="w-4 h-4 text-[#D4FF00] mt-0.5 shrink-0" />
            <div>
              <p className="font-semibold text-[#858B92]">Department</p>
              <p className="text-sm font-bold text-[#F5F5F5]">{subject.department}</p>
            </div>
          </div>

          <div className="flex items-start space-x-3 p-3 rounded-lg bg-[#111315] border border-[#272A2E]">
            <Layers className="w-4 h-4 text-[#D4FF00] mt-0.5 shrink-0" />
            <div>
              <p className="font-semibold text-[#858B92]">Semester & Section</p>
              <p className="text-sm font-bold text-[#F5F5F5]">
                Semester {subject.semester} - Section {subject.section || 'A'}
              </p>
            </div>
          </div>

          <div className="flex items-start space-x-3 p-3 rounded-lg bg-[#111315] border border-[#272A2E]">
            <Calendar className="w-4 h-4 text-[#D4FF00] mt-0.5 shrink-0" />
            <div>
              <p className="font-semibold text-[#858B92]">Academic Year</p>
              <p className="text-sm font-bold text-[#F5F5F5]">{subject.academicYear || 'N/A'}</p>
            </div>
          </div>
        </div>

        <div className="mt-4 pt-4 border-t border-[#232629] flex flex-wrap items-center justify-between gap-3 text-xs">
          <div className="flex items-center space-x-2">
            <UserCheck className="w-4 h-4 text-[#D4FF00]" />
            <span className="font-semibold text-[#A1A1AA]">Assigned Faculty:</span>
            <span className="font-bold text-[#F5F5F5]">
              {subject.assignedFacultyName || 'Not Assigned'}
            </span>
          </div>
          <StatusBadge status={subject.status || 'ACTIVE'} />
        </div>

        {!cloudDemo && (
          <div className="mt-4 pt-4 border-t border-[#232629] flex flex-col sm:flex-row items-stretch sm:items-center gap-2">
            <select
              value={selectedFacultyUserId}
              onChange={(e) => setSelectedFacultyUserId(e.target.value)}
              className={selectClass}
              aria-label="Select faculty member to assign"
            >
              <option value="">Choose faculty to assign...</option>
              {facultyList
                .filter((f) => f.userId && f.status === 'ACTIVE')
                .map((f) => (
                  <option key={f.id} value={String(f.userId)}>
                    {f.name} ({f.department})
                  </option>
                ))}
            </select>
            <Button
              variant="outline"
              size="sm"
              className="shrink-0"
              isLoading={assigningFaculty}
              disabled={!selectedFacultyUserId}
              onClick={handleAssignFaculty}
            >
              Assign Faculty
            </Button>
          </div>
        )}
      </Card>

      {/* Student Enrollments Card */}
      <Card
        title="Enrolled Students"
        subtitle={`${enrollments.length} student${enrollments.length === 1 ? '' : 's'} assigned to this subject`}
      >
        {!cloudDemo && (
          <div className="flex flex-col sm:flex-row items-stretch sm:items-center gap-2 pb-4 mb-4 border-b border-[#232629]">
            <select
              value={selectedStudentUserId}
              onChange={(e) => setSelectedStudentUserId(e.target.value)}
              className={selectClass}
              aria-label="Select student to enroll"
            >
              <option value="">Select an active student to enroll...</option>
              {availableStudentsToEnroll.map((s) => (
                <option key={s.id} value={String(s.userId)}>
                  {s.rollNumber} — {s.name} ({s.department}, Sem {s.semester}-{s.section})
                </option>
              ))}
            </select>
            <Button
              variant="primary"
              size="sm"
              className="shrink-0"
              icon={<UserPlus className="w-3.5 h-3.5" />}
              isLoading={enrolling}
              disabled={!selectedStudentUserId}
              onClick={handleEnrollStudent}
            >
              Enroll Student
            </Button>
          </div>
        )}

        {enrollments.length === 0 ? (
          <p className="text-xs text-[#858B92] py-4 text-center">
            No explicit student enrollments recorded yet for this subject.
          </p>
        ) : (
          <div className="divide-y divide-[#232629]">
            {enrollments.map((enr) => {
              const sUserId = enr.studentUserId ?? enr.student_user_id ?? enr.userId;
              const sName = enr.studentName || enr.fullName || enr.full_name || enr.name || `User #${sUserId}`;
              const sRoll = enr.studentId || enr.rollNumber || enr.student_id || '';
              return (
                <div
                  key={`${sUserId}-${enr.id || ''}`}
                  className="py-3 flex flex-wrap items-center justify-between gap-2 text-xs"
                >
                  <div className="min-w-0">
                    <p className="font-semibold text-[#F5F5F5] truncate">{sName}</p>
                    <p className="font-mono text-[11px] text-[#858B92]">
                      {sRoll || `User ID ${sUserId}`}{enr.email ? ` · ${enr.email}` : ''}
                    </p>
                  </div>
                  {!cloudDemo && sUserId && (
                    <Button
                      variant="ghost"
                      size="sm"
                      icon={<UserMinus className="w-3.5 h-3.5 text-[#F87171]" />}
                      isLoading={removingStudentId === sUserId}
                      onClick={() => handleUnenrollStudent(sUserId)}
                    >
                      Remove
                    </Button>
                  )}
                </div>
              );
            })}
          </div>
        )}
      </Card>

      {/* Edit Subject Modal */}
      <Modal
        isOpen={editOpen}
        onClose={() => !savingEdit && setEditOpen(false)}
        title="Edit Subject"
        subtitle={`Updating ${subject.code}`}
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
              label="Subject Code *"
              value={editForm.code}
              onChange={(e) => setEditForm({ ...editForm, code: e.target.value.toUpperCase() })}
              required
            />
            <FormInput
              label="Subject Name *"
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
                  <option key={d.value} value={d.value}>{d.label}</option>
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
              <label className="block text-xs font-medium text-[#A1A1AA] mb-1.5">Semester</label>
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
            label="Academic Year"
            value={editForm.academicYear}
            onChange={(e) => setEditForm({ ...editForm, academicYear: e.target.value })}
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

      {/* Delete Confirmation Dialog */}
      <ConfirmDialog
        isOpen={deleteOpen}
        onClose={() => {
          if (!deleting) {
            setDeleteOpen(false);
            setDeleteError(null);
          }
        }}
        onConfirm={handleConfirmDelete}
        title="Delete Subject?"
        message={
          deleteError
            ? deleteError
            : `Permanently delete ${subject.code} - ${subject.name}? Subjects with historical attendance sessions cannot be deleted and should be set to INACTIVE instead.`
        }
        confirmLabel="Delete Subject"
        cancelLabel="Cancel"
        isDanger={true}
        isLoading={deleting}
      />
    </div>
  );
};
