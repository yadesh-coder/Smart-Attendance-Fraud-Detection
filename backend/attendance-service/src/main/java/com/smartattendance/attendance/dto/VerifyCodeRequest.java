package com.smartattendance.attendance.dto;

public class VerifyCodeRequest {
    private String sessionId;
    private String attendanceCode;

    public VerifyCodeRequest() {}

    public VerifyCodeRequest(String attendanceCode) {
        this.attendanceCode = attendanceCode;
    }

    public VerifyCodeRequest(String sessionId, String attendanceCode) {
        this.sessionId = sessionId;
        this.attendanceCode = attendanceCode;
    }

    public String getSessionId() {
        return sessionId;
    }

    public void setSessionId(String sessionId) {
        this.sessionId = sessionId;
    }

    public String getAttendanceCode() {
        return attendanceCode;
    }

    public void setAttendanceCode(String attendanceCode) {
        this.attendanceCode = attendanceCode;
    }
}
