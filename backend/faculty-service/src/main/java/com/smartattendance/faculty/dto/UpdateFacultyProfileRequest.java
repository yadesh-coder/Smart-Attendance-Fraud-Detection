package com.smartattendance.faculty.dto;

import com.fasterxml.jackson.annotation.JsonAlias;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

/**
 * Restricted self-service DTO for faculty profile updates.
 * Only fullName/name and phone may be modified by the faculty member.
 * Protected fields (email, role, employeeId, department, designation, status, userId) are ignored.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public class UpdateFacultyProfileRequest {

    @JsonAlias({"name"})
    private String fullName;
    private String phone;

    public UpdateFacultyProfileRequest() {}

    public UpdateFacultyProfileRequest(String fullName, String phone) {
        this.fullName = fullName;
        this.phone = phone;
    }

    public String getFullName() {
        return fullName;
    }

    public void setFullName(String fullName) {
        this.fullName = fullName;
    }

    public String getPhone() {
        return phone;
    }

    public void setPhone(String phone) {
        this.phone = phone;
    }
}
