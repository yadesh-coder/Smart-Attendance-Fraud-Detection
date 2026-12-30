package com.smartattendance.cloud.admin;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public final class AdminDtos {

    private AdminDtos() {}

    public record DepartmentRequest(
            @NotBlank(message = "Department name is required.")
            @Size(max = 150, message = "Department name must not exceed 150 characters.")
            String name,

            @Size(max = 50, message = "Department code must not exceed 50 characters.")
            String code
    ) {}

    public record CreateFacultyRequest(
            @NotBlank(message = "College email is required.")
            @Size(max = 150)
            String email,

            @NotBlank(message = "Initial password is required.")
            @Size(min = 6, max = 128, message = "Initial password must be between 6 and 128 characters.")
            String password,

            @NotBlank(message = "Full name is required.")
            @Size(max = 255)
            String fullName,

            String name,

            @NotBlank(message = "Employee ID is required.")
            @Size(max = 50)
            String employeeId,

            @NotBlank(message = "Department is required.")
            @Size(max = 255)
            String department,

            @Size(max = 255)
            String designation,

            @Size(max = 20)
            String phone,

            @Pattern(regexp = "^(ACTIVE|INACTIVE)?$", message = "Status must be ACTIVE or INACTIVE.")
            String status
    ) {
        public String resolvedName() {
            return (fullName != null && !fullName.isBlank()) ? fullName.trim() : (name == null ? "" : name.trim());
        }
    }

    public record UpdateFacultyRequest(
            @Size(max = 255) String fullName,
            @Size(max = 255) String name,
            @Size(max = 50) String employeeId,
            @Size(max = 255) String department,
            @Size(max = 255) String designation,
            @Size(max = 20) String phone,
            @Pattern(regexp = "^(ACTIVE|INACTIVE)?$", message = "Status must be ACTIVE or INACTIVE.")
            String status
    ) {
        public String resolvedName() {
            if (fullName != null && !fullName.isBlank()) return fullName.trim();
            if (name != null && !name.isBlank()) return name.trim();
            return null;
        }
    }

    public record CreateStudentRequest(
            @NotBlank(message = "College email is required.")
            @Size(max = 150)
            String email,

            @NotBlank(message = "Initial password is required.")
            @Size(min = 6, max = 128, message = "Initial password must be between 6 and 128 characters.")
            String password,

            @NotBlank(message = "Full name is required.")
            @Size(max = 255)
            String fullName,

            String name,

            @NotBlank(message = "Student ID / register number is required.")
            @Size(max = 50)
            String studentId,

            String rollNumber,

            @NotBlank(message = "Department is required.")
            @Size(max = 255)
            String department,

            @Size(max = 255)
            String course,

            // In the verified schema, students.academic_year stores the semester (1..8).
            String semester,
            String academicYear,

            @NotBlank(message = "Section is required.")
            @Size(max = 20)
            String section,

            @Size(max = 20)
            String phone,

            @Pattern(regexp = "^(ACTIVE|INACTIVE)?$", message = "Status must be ACTIVE or INACTIVE.")
            String status
    ) {
        public String resolvedName() {
            return (fullName != null && !fullName.isBlank()) ? fullName.trim() : (name == null ? "" : name.trim());
        }
        public String resolvedStudentId() {
            return (studentId != null && !studentId.isBlank()) ? studentId.trim() : (rollNumber == null ? "" : rollNumber.trim());
        }
    }

    public record UpdateStudentRequest(
            @Size(max = 255) String fullName,
            @Size(max = 255) String name,
            @Size(max = 50) String studentId,
            @Size(max = 255) String department,
            @Size(max = 255) String course,
            String semester,
            String academicYear,
            @Size(max = 20) String section,
            @Size(max = 20) String phone,
            @Pattern(regexp = "^(ACTIVE|INACTIVE)?$", message = "Status must be ACTIVE or INACTIVE.")
            String status
    ) {
        public String resolvedName() {
            if (fullName != null && !fullName.isBlank()) return fullName.trim();
            if (name != null && !name.isBlank()) return name.trim();
            return null;
        }
    }

    public record CreateSubjectRequest(
            @NotBlank(message = "Subject code is required.")
            @Size(max = 50)
            String subjectCode,

            @NotBlank(message = "Subject name is required.")
            @Size(max = 255)
            String subjectName,

            @Size(max = 100)
            String subjectId,

            @NotBlank(message = "Department is required.")
            @Size(max = 100)
            String department,

            @Size(max = 100)
            String course,

            @Size(max = 50)
            String academicYear,

            @NotBlank(message = "Semester is required.")
            @Size(max = 20)
            String semester,

            @NotBlank(message = "Section is required.")
            @Size(max = 20)
            String section,

            Long facultyUserId,

            @Pattern(regexp = "^(ACTIVE|INACTIVE)?$", message = "Status must be ACTIVE or INACTIVE.")
            String status
    ) {}

    public record UpdateSubjectRequest(
            @Size(max = 50) String subjectCode,
            @Size(max = 255) String subjectName,
            @Size(max = 100) String department,
            @Size(max = 100) String course,
            @Size(max = 50) String academicYear,
            @Size(max = 20) String semester,
            @Size(max = 20) String section,
            Long facultyUserId,
            @Pattern(regexp = "^(ACTIVE|INACTIVE)?$", message = "Status must be ACTIVE or INACTIVE.")
            String status
    ) {}

    public record EnrollStudentRequest(
            @NotNull(message = "studentUserId is required.")
            Long studentUserId
    ) {}

    public record AssignFacultyRequest(
            @NotNull(message = "facultyUserId is required.")
            Long facultyUserId
    ) {}

    public record UpdateUserStatusRequest(
            @NotBlank(message = "Status is required.")
            @Pattern(regexp = "^(ACTIVE|INACTIVE)$", message = "Status must be ACTIVE or INACTIVE.")
            String status
    ) {}

    public record ResetPasswordRequest(
            @NotBlank(message = "New initial password is required.")
            @Size(min = 10, max = 128, message = "New password must be between 10 and 128 characters.")
            String newPassword
    ) {}

    public record UpdateAdminProfileRequest(
            @NotBlank(message = "Display name is required.")
            @Size(min = 2, max = 255)
            String name,

            @Size(max = 20, message = "Phone number must not exceed 20 characters.")
            String phone
    ) {}
}
