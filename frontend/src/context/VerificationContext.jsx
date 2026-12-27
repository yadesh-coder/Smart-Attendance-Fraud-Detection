import React, { createContext, useContext, useState, useEffect } from 'react';
import { useAuth } from './AuthContext';

const initialStepData = {
  sessionId: null,
  attemptId: null,

  qrVerified: false,
  qrData: null,
  qrStatus: 'PENDING',
  rawQrStatus: 'NOT_AVAILABLE',

  faceVerified: false,
  faceConfidence: 0,
  faceStatus: 'PENDING',
  rawFaceStatus: 'NOT_AVAILABLE',

  locationVerified: false,
  latitude: null,
  longitude: null,
  locationStatus: 'PENDING',
  rawLocationStatus: 'NOT_AVAILABLE',

  deviceVerified: false,
  deviceStatus: 'PENDING',
  rawDeviceStatus: 'NOT_AVAILABLE',

  overallStatus: 'PENDING',
  finalAttendanceStatus: null,
  fraudStatus: null,
  riskLevel: null,

  mlAnomalyScore: null,
  mlAnomalyLabel: null,

  finalDecision: null,
};

const VerificationContext = createContext(undefined);

export const VerificationProvider = ({ children }) => {
  const { user } = useAuth();
  const [activeSession, setActiveSessionState] = useState(null);
  const [stepData, setStepData] = useState(initialStepData);
  const userKey = user ? `${user.userId ?? user.id ?? user.email}:${user.role ?? ''}` : 'anon';

  // Ensure a previous user's verification state never leaks across logout / account switch.
  useEffect(() => {
    setActiveSessionState(null);
    setStepData(initialStepData);
  }, [userKey]);

  const handleSetActiveSession = (session) => {
    setActiveSessionState(session);
    if (session) {
      setStepData((prev) => ({ ...prev, sessionId: session.id }));
    }
  };

  const updateStepData = (data) => {
    setStepData((prev) => ({ ...prev, ...data }));
  };

  const resetVerification = () => {
    setActiveSessionState(null);
    setStepData(initialStepData);
  };

  return (
    <VerificationContext.Provider
      value={{
        activeSession,
        stepData,
        setActiveSession: handleSetActiveSession,
        updateStepData,
        resetVerification,
      }}
    >
      {children}
    </VerificationContext.Provider>
  );
};

export const useVerification = () => {
  const context = useContext(VerificationContext);
  if (!context) {
    throw new Error('useVerification must be used within a VerificationProvider');
  }
  return context;
};
