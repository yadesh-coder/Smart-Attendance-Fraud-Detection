import React, { useState, useEffect } from 'react';
import { useParams, useNavigate } from 'react-router-dom';
import { PageHeader } from '../../components/layout/PageHeader';
import { Card } from '../../components/common/Card';
import { Button } from '../../components/common/Button';
import { StatusBadge } from '../../components/common/StatusBadge';
import { facultyService } from '../../services/facultyService';
import { isProductionMode } from '../../utils/backendMode';
import { ArrowLeft, Edit, ShieldCheck, CheckCircle2, Clock, AlertCircle } from 'lucide-react';

export const FacultyStudentDetails = () => {
  const { id } = useParams();
  const navigate = useNavigate();

  const [student, setStudent] = useState(null);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState(null);
  const [resettingDevice, setResettingDevice] = useState(false);
  const [deviceResetMessage, setDeviceResetMessage] = useState(null);

  const handleResetDevice = async () => {
    if (!student?.id) return;
    setResettingDevice(true);
    setError(null);
    setDeviceResetMessage(null);
    try {
      const updated = await facultyService.resetStudentDevice(student.id);
      setStudent((prev) => ({
        ...prev,
        ...updated,
        deviceRegistered: !!updated?.deviceRegistered,
        deviceEnrollmentStatus: updated?.deviceEnrollmentStatus || 'PENDING',
      }));
      setDeviceResetMessage('Device binding reset approved. Student can now enroll a new device.');
    } catch (err) {
      setError(err?.message || 'Failed to reset student device binding.');
    } finally {
      setResettingDevice(false);
    }
  };

  useEffect(() => {
    let isMounted = true;
    const fetchDetails = async () => {
      if (!id) return;
      setLoading(true);
      setError(null);
      try {
        const data = await facultyService.getStudentById(id);
        if (isMounted) {
          setStudent(data);
        }
      } catch (err) {
        if (isMounted) {
          setError('Failed to fetch student profile details from backend.');
        }
      } finally {
        if (isMounted) {
          setLoading(false);
        }
      }
    };

    fetchDetails();
    return () => {
      isMounted = false;
    };
  }, [id]);

  if (loading) {
    return <div className="p-8 text-center text-xs text-slate-400">Loading student profile details...</div>;
  }

  return (
    <div className="space-y-6 max-w-4xl mx-auto">
      <div className="flex items-center justify-between">
        <div className="flex items-center space-x-3">
          <button
            onClick={() => navigate('/faculty/students')}
            className="p-2 text-slate-500 hover:text-slate-800 dark:hover:text-slate-200 rounded-lg border border-slate-200 dark:border-slate-800"
          >
            <ArrowLeft className="w-4 h-4" />
          </button>
          <PageHeader
            title={student ? student.name : 'Student Profile'}
            subtitle={student ? `ID: ${student.rollNumber}` : 'Faculty view of student profile'}
          />
        </div>

        {student && !isProductionMode() && (
          <Button
            variant="outline"
            size="sm"
            icon={<Edit className="w-4 h-4" />}
            onClick={() => navigate(`/faculty/students/${student.id}/edit`)}
          >
            Edit Profile
          </Button>
        )}
      </div>

      {error && (
        <div className="p-4 rounded-xl bg-red-50 dark:bg-red-950/50 border border-red-200 dark:border-red-800 text-red-700 dark:text-red-300 text-xs flex items-center space-x-2">
          <AlertCircle className="w-4 h-4 shrink-0" />
          <span>{error}</span>
        </div>
      )}

      {!student ? (
        <Card>
          <div className="p-8 text-center text-slate-500 text-xs">
            Student record with ID "{id}" was not returned by the backend server.
          </div>
        </Card>
      ) : (
        <div className="grid grid-cols-1 lg:grid-cols-3 gap-6">
          {/* Main Info */}
          <Card className="lg:col-span-2" title="Academic & Personal Overview">
            <div className="grid grid-cols-1 sm:grid-cols-2 gap-4 text-xs">
              <div>
                <p className="text-slate-400 font-medium">Roll / Student ID</p>
                <p className="font-mono font-bold text-slate-900 dark:text-slate-100 mt-0.5">
                  {student.rollNumber}
                </p>
              </div>

              <div>
                <p className="text-slate-400 font-medium">Full Name</p>
                <p className="font-bold text-slate-900 dark:text-slate-100 mt-0.5">
                  {student.name}
                </p>
              </div>

              <div>
                <p className="text-slate-400 font-medium">Official Email</p>
                <p className="font-medium text-slate-800 dark:text-slate-200 mt-0.5">
                  {student.email}
                </p>
              </div>

              <div>
                <p className="text-slate-400 font-medium">Department</p>
                <p className="font-medium text-slate-800 dark:text-slate-200 mt-0.5">
                  {student.department}
                </p>
              </div>

              <div>
                <p className="text-slate-400 font-medium">Semester & Section</p>
                <p className="font-medium text-slate-800 dark:text-slate-200 mt-0.5">
                  Semester {student.semester} - Section {student.section}
                </p>
              </div>

              <div>
                <p className="text-slate-400 font-medium">Account Status</p>
                <div className="mt-1">
                  <StatusBadge status={student.status} />
                </div>
              </div>
            </div>
          </Card>

          {/* Verification Checklist */}
          <Card title="Security & Biometric Status">
            <div className="space-y-4 text-xs">
              <div className="flex items-center justify-between p-3 rounded-lg border border-slate-200 dark:border-slate-800">
                <div className="flex items-center space-x-2">
                  <CheckCircle2 className="w-4 h-4 text-emerald-500" />
                  <span className="font-semibold text-slate-800 dark:text-slate-200">
                    Personal Details
                  </span>
                </div>
                <span className="text-[10px] font-bold text-emerald-600 uppercase">Registered</span>
              </div>

              <div className="flex items-center justify-between p-3 rounded-lg border border-slate-200 dark:border-slate-800">
                <div className="flex items-center space-x-2">
                  {student.faceRegistered || student.faceEnrollmentStatus === 'COMPLETED' || student.faceEnrollmentStatus === 'REGISTERED' ? (
                    <CheckCircle2 className="w-4 h-4 text-emerald-500" />
                  ) : (
                    <Clock className="w-4 h-4 text-amber-500" />
                  )}
                  <span className="font-semibold text-slate-800 dark:text-slate-200">
                    Face Biometrics
                  </span>
                </div>
                <span
                  className={`text-[10px] font-bold uppercase ${
                    student.faceRegistered || student.faceEnrollmentStatus === 'COMPLETED' || student.faceEnrollmentStatus === 'REGISTERED' ? 'text-emerald-600' : 'text-amber-600'
                  }`}
                >
                  {student.faceRegistered || student.faceEnrollmentStatus === 'COMPLETED' || student.faceEnrollmentStatus === 'REGISTERED' ? 'REGISTERED' : 'Pending Setup'}
                </span>
              </div>

              <div className="flex items-center justify-between p-3 rounded-lg border border-slate-200 dark:border-slate-800">
                <div className="flex items-center space-x-2">
                  {student.deviceRegistered || student.deviceEnrollmentStatus === 'COMPLETED' || student.deviceEnrollmentStatus === 'REGISTERED' ? (
                    <CheckCircle2 className="w-4 h-4 text-emerald-500" />
                  ) : (
                    <Clock className="w-4 h-4 text-amber-500" />
                  )}
                  <span className="font-semibold text-slate-800 dark:text-slate-200">
                    Device Fingerprint
                  </span>
                </div>
                <span
                  className={`text-[10px] font-bold uppercase ${
                    student.deviceRegistered || student.deviceEnrollmentStatus === 'COMPLETED' || student.deviceEnrollmentStatus === 'REGISTERED' ? 'text-emerald-600' : 'text-amber-600'
                  }`}
                >
                  {student.deviceRegistered || student.deviceEnrollmentStatus === 'COMPLETED' || student.deviceEnrollmentStatus === 'REGISTERED' ? 'REGISTERED' : 'Pending Device'}
                </span>
              </div>

              {(student.deviceRegistered || student.deviceEnrollmentStatus === 'COMPLETED' || student.deviceEnrollmentStatus === 'REGISTERED') && (
                isProductionMode() ? (
                  <div className="p-2.5 rounded-lg bg-slate-50 dark:bg-slate-800/40 border border-slate-200 dark:border-slate-800 text-slate-500 dark:text-slate-400 text-[11px]">
                    Device resets require Administrator approval in production mode.
                  </div>
                ) : (
                  <div className="flex justify-end">
                    <Button
                      variant="outline"
                      size="sm"
                      disabled={resettingDevice}
                      onClick={handleResetDevice}
                    >
                      {resettingDevice ? 'Resetting Device...' : 'Approve Device Reset'}
                    </Button>
                  </div>
                )
              )}

              {deviceResetMessage && (
                <div className="p-2.5 rounded-lg bg-emerald-50 dark:bg-emerald-950/40 border border-emerald-200 dark:border-emerald-800 text-emerald-700 dark:text-emerald-300 text-[11px]">
                  {deviceResetMessage}
                </div>
              )}

              <div className="p-3 bg-[#14171A] border border-[#2A2E33] rounded-xl text-[#D4D4D8] text-[11px]">
                <div className="flex items-center space-x-1.5 font-bold mb-1">
                  <ShieldCheck className="w-4 h-4 text-[#D4FF00]" />
                  <span>Privacy Notice</span>
                </div>
                Raw face embedding vectors and hardware device hash tokens are encrypted and managed server-side.
              </div>
            </div>
          </Card>
        </div>
      )}
    </div>
  );
};
