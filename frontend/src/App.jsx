import React, { Suspense, lazy } from 'react';
import { BrowserRouter, Routes, Route, Navigate } from 'react-router-dom';
import { AuthProvider, useAuth } from './context/AuthContext';
import { ToastProvider } from './context/ToastContext';
import { VerificationProvider } from './context/VerificationContext';
import { LoadingSpinner } from './components/common/LoadingSpinner';

// Eager Auth & Landing Pages (fast initial paint)
import { LoginPage } from './pages/auth/LoginPage';
import { LandingPage } from './pages/LandingPage';

// Layout & Route Protection
import { DashboardLayout } from './components/layout/DashboardLayout';
import { ProtectedRoute } from './routes/ProtectedRoute';
import { RoleRoute } from './routes/RoleRoute';

const lazyNamed = (loader, exportName) =>
  lazy(() => loader().then((m) => ({ default: m[exportName] })));

// Lazy-loaded Admin Pages
const AdminDashboard = lazyNamed(() => import('./pages/admin/AdminDashboard'), 'AdminDashboard');
const DepartmentManagement = lazyNamed(() => import('./pages/admin/DepartmentManagement'), 'DepartmentManagement');
const FacultyManagement = lazyNamed(() => import('./pages/admin/FacultyManagement'), 'FacultyManagement');
const AddFaculty = lazyNamed(() => import('./pages/admin/AddFaculty'), 'AddFaculty');
const FacultyDetails = lazyNamed(() => import('./pages/admin/FacultyDetails'), 'FacultyDetails');
const EditFaculty = lazyNamed(() => import('./pages/admin/EditFaculty'), 'EditFaculty');
const StudentManagement = lazyNamed(() => import('./pages/admin/StudentManagement'), 'StudentManagement');
const StudentDetails = lazyNamed(() => import('./pages/admin/StudentDetails'), 'StudentDetails');
const SubjectManagement = lazyNamed(() => import('./pages/admin/SubjectManagement'), 'SubjectManagement');
const SubjectDetails = lazyNamed(() => import('./pages/admin/SubjectDetails'), 'SubjectDetails');
const FraudMonitoring = lazyNamed(() => import('./pages/admin/FraudMonitoring'), 'FraudMonitoring');
const FraudDetails = lazyNamed(() => import('./pages/admin/FraudDetails'), 'FraudDetails');
const SystemSettings = lazyNamed(() => import('./pages/admin/SystemSettings'), 'SystemSettings');
const AdminProfile = lazyNamed(() => import('./pages/admin/AdminProfile'), 'AdminProfile');

// Lazy-loaded Faculty Pages
const FacultyDashboard = lazyNamed(() => import('./pages/faculty/FacultyDashboard'), 'FacultyDashboard');
const FacultyStudents = lazyNamed(() => import('./pages/faculty/FacultyStudents'), 'FacultyStudents');
const FacultyAddStudent = lazyNamed(() => import('./pages/faculty/FacultyAddStudent'), 'FacultyAddStudent');
const FacultyStudentDetails = lazyNamed(() => import('./pages/faculty/FacultyStudentDetails'), 'FacultyStudentDetails');
const FacultyEditStudent = lazyNamed(() => import('./pages/faculty/FacultyEditStudent'), 'FacultyEditStudent');
const FacultySubjects = lazyNamed(() => import('./pages/faculty/FacultySubjects'), 'FacultySubjects');
const FacultyAddSubject = lazyNamed(() => import('./pages/faculty/FacultyAddSubject'), 'FacultyAddSubject');
const FacultySubjectDetails = lazyNamed(() => import('./pages/faculty/FacultySubjectDetails'), 'FacultySubjectDetails');
const AttendanceSessions = lazyNamed(() => import('./pages/faculty/AttendanceSessions'), 'AttendanceSessions');
const CreateAttendanceSession = lazyNamed(() => import('./pages/faculty/CreateAttendanceSession'), 'CreateAttendanceSession');
const SessionDetails = lazyNamed(() => import('./pages/faculty/SessionDetails'), 'SessionDetails');
const FacultyFraudAlerts = lazyNamed(() => import('./pages/faculty/FacultyFraudAlerts'), 'FacultyFraudAlerts');
const FacultyFraudDetails = lazyNamed(() => import('./pages/faculty/FacultyFraudDetails'), 'FacultyFraudDetails');
const FacultyAnalytics = lazyNamed(() => import('./pages/faculty/FacultyAnalytics'), 'FacultyAnalytics');
const FacultyReports = lazyNamed(() => import('./pages/faculty/FacultyReports'), 'FacultyReports');
const FacultyProfile = lazyNamed(() => import('./pages/faculty/FacultyProfile'), 'FacultyProfile');

// Lazy-loaded Student Pages
const StudentDashboard = lazyNamed(() => import('./pages/student/StudentDashboard'), 'StudentDashboard');
const StudentChangePasswordPage = lazyNamed(() => import('./pages/student/StudentChangePasswordPage'), 'StudentChangePasswordPage');
const FirstTimeSetup = lazyNamed(() => import('./pages/student/FirstTimeSetup'), 'FirstTimeSetup');
const LiveSessions = lazyNamed(() => import('./pages/student/LiveSessions'), 'LiveSessions');
const StudentVerification = lazyNamed(() => import('./pages/student/StudentVerification'), 'StudentVerification');
const QRVerificationPage = lazyNamed(() => import('./pages/student/QRVerificationPage'), 'QRVerificationPage');
const FaceVerificationPage = lazyNamed(() => import('./pages/student/FaceVerificationPage'), 'FaceVerificationPage');
const LocationVerificationPage = lazyNamed(() => import('./pages/student/LocationVerificationPage'), 'LocationVerificationPage');
const DeviceVerificationPage = lazyNamed(() => import('./pages/student/DeviceVerificationPage'), 'DeviceVerificationPage');
const VerificationSummaryPage = lazyNamed(() => import('./pages/student/VerificationSummaryPage'), 'VerificationSummaryPage');
const VerificationResultPage = lazyNamed(() => import('./pages/student/VerificationResultPage'), 'VerificationResultPage');
const StudentAttendance = lazyNamed(() => import('./pages/student/StudentAttendance'), 'StudentAttendance');
const StudentAttendanceDetails = lazyNamed(() => import('./pages/student/StudentAttendanceDetails'), 'StudentAttendanceDetails');
const StudentProfile = lazyNamed(() => import('./pages/student/StudentProfile'), 'StudentProfile');

const RouteFallback = () => (
  <div className="py-16 flex justify-center">
    <LoadingSpinner label="Loading page..." size="lg" />
  </div>
);

const RootRedirect = () => {
  const { isAuthenticated, user, isLoggingOut, authStatus } = useAuth();

  if (isLoggingOut || authStatus === 'LOGGING_OUT' || !isAuthenticated || !user) {
    return <LandingPage />;
  }

  if (user.mustChangePassword) {
    if (user.role === 'ADMIN') {
      return <Navigate to="/admin/profile" replace />;
    }
    if (user.role === 'STUDENT') {
      return <Navigate to="/student/change-password" replace />;
    }
    if (user.role === 'FACULTY') {
      return <Navigate to="/faculty/profile" replace />;
    }
  }

  switch (user.role) {
    case 'ADMIN':
      return <Navigate to="/admin/dashboard" replace />;
    case 'FACULTY':
      return <Navigate to="/faculty/dashboard" replace />;
    case 'STUDENT':
    default:
      return <Navigate to="/student/dashboard" replace />;
  }
};

export default function App() {
  return (
    <BrowserRouter basename={import.meta.env.BASE_URL}>
      <AuthProvider>
        <ToastProvider>
          <VerificationProvider>
            <Suspense fallback={<RouteFallback />}>
              <Routes>
                {/* Public Routes */}
                <Route path="/login" element={<LoginPage />} />
                <Route path="/" element={<RootRedirect />} />

                {/* Protected Role-based Dashboard Routes */}
                <Route element={<ProtectedRoute />}>
                  <Route element={<DashboardLayout />}>
                    {/* Admin Routes */}
                    <Route element={<RoleRoute allowedRoles={['ADMIN']} />}>
                      <Route path="/admin/dashboard" element={<AdminDashboard />} />

                      {/* Faculty Management */}
                      <Route path="/admin/faculty" element={<FacultyManagement />} />
                      <Route path="/admin/faculty/add" element={<AddFaculty />} />
                      <Route path="/admin/faculty/:id" element={<FacultyDetails />} />
                      <Route path="/admin/faculty/:id/edit" element={<EditFaculty />} />

                      {/* Student View */}
                      <Route path="/admin/students" element={<StudentManagement />} />
                      <Route path="/admin/students/:id" element={<StudentDetails />} />

                      {/* Subject View */}
                      <Route path="/admin/subjects" element={<SubjectManagement />} />
                      <Route path="/admin/subjects/:id" element={<SubjectDetails />} />

                      {/* Department View */}
                      <Route path="/admin/departments" element={<DepartmentManagement />} />

                      {/* Fraud Monitoring */}
                      <Route path="/admin/fraud" element={<FraudMonitoring />} />
                      <Route path="/admin/fraud/:id" element={<FraudDetails />} />

                      {/* Settings & Profile */}
                      <Route path="/admin/settings" element={<SystemSettings />} />
                      <Route path="/admin/profile" element={<AdminProfile />} />
                    </Route>

                    {/* Faculty Routes */}
                    <Route element={<RoleRoute allowedRoles={['FACULTY']} />}>
                      <Route path="/faculty/dashboard" element={<FacultyDashboard />} />

                      {/* Student Management */}
                      <Route path="/faculty/students" element={<FacultyStudents />} />
                      <Route path="/faculty/students/add" element={<FacultyAddStudent />} />
                      <Route path="/faculty/students/:id" element={<FacultyStudentDetails />} />
                      <Route path="/faculty/students/:id/edit" element={<FacultyEditStudent />} />

                      {/* Subject Management */}
                      <Route path="/faculty/subjects" element={<FacultySubjects />} />
                      <Route path="/faculty/subjects/add" element={<FacultyAddSubject />} />
                      <Route path="/faculty/subjects/:id" element={<FacultySubjectDetails />} />

                      {/* Attendance Sessions */}
                      <Route path="/faculty/sessions" element={<AttendanceSessions />} />
                      <Route path="/faculty/sessions/create" element={<CreateAttendanceSession />} />
                      <Route path="/faculty/sessions/:id" element={<SessionDetails />} />

                      {/* Fraud Monitoring */}
                      <Route path="/faculty/fraud-alerts" element={<FacultyFraudAlerts />} />
                      <Route path="/faculty/fraud-alerts/:id" element={<FacultyFraudDetails />} />

                      {/* Attendance Analytics & Reports */}
                      <Route path="/faculty/analytics" element={<FacultyAnalytics />} />
                      <Route path="/faculty/reports" element={<FacultyReports />} />
                      <Route path="/faculty/profile" element={<FacultyProfile />} />
                    </Route>

                    {/* Student Routes */}
                    <Route element={<RoleRoute allowedRoles={['STUDENT']} />}>
                      <Route path="/student/dashboard" element={<StudentDashboard />} />
                      <Route path="/student/change-password" element={<StudentChangePasswordPage />} />
                      <Route path="/student/first-time-setup" element={<FirstTimeSetup />} />
                      <Route path="/student/live-sessions" element={<LiveSessions />} />
                      <Route path="/student/verification" element={<StudentVerification />} />
                      <Route path="/student/verification/qr" element={<QRVerificationPage />} />
                      <Route path="/student/verification/face" element={<FaceVerificationPage />} />
                      <Route path="/student/verification/location" element={<LocationVerificationPage />} />
                      <Route path="/student/verification/device" element={<DeviceVerificationPage />} />
                      <Route path="/student/verification/summary" element={<VerificationSummaryPage />} />
                      <Route path="/student/verification/result" element={<VerificationResultPage />} />
                      <Route path="/student/attendance" element={<StudentAttendance />} />
                      <Route path="/student/attendance/:id" element={<StudentAttendanceDetails />} />
                      <Route path="/student/profile" element={<StudentProfile />} />
                    </Route>
                  </Route>
                </Route>

                {/* Catch-all Wildcard Route */}
                <Route path="*" element={<RootRedirect />} />
              </Routes>
            </Suspense>
          </VerificationProvider>
        </ToastProvider>
      </AuthProvider>
    </BrowserRouter>
  );
}
