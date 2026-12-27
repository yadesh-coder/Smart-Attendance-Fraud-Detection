package com.smartattendance.faculty;

import com.smartattendance.faculty.entity.FacultyEntity;
import com.smartattendance.faculty.entity.StudentSubjectAssignmentEntity;
import com.smartattendance.faculty.entity.SubjectEntity;
import com.smartattendance.faculty.repository.FacultyRepository;
import com.smartattendance.faculty.repository.StudentSubjectAssignmentRepository;
import com.smartattendance.faculty.repository.SubjectRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import static org.hamcrest.Matchers.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class InternalSubjectControllerTests {

    private static final String SECRET = "test-internal-service-secret";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private FacultyRepository facultyRepository;

    @Autowired
    private SubjectRepository subjectRepository;

    @Autowired
    private StudentSubjectAssignmentRepository assignmentRepository;

    @BeforeEach
    void setUp() {
        assignmentRepository.deleteAll();
        subjectRepository.deleteAll();
        facultyRepository.deleteAll();

        facultyRepository.saveAndFlush(new FacultyEntity(
                2L, "EMP_INT_1", "Internal Test Faculty", "fac.int@test.local", "123456", "CSE", "Prof", "ACTIVE"));

        SubjectEntity sub = new SubjectEntity("SUB_INT_1", "CS501", "Distributed Systems", "CSE", "B.Tech", "2026-2027", "5", "A", 2L);
        subjectRepository.saveAndFlush(sub);

        assignmentRepository.saveAndFlush(new StudentSubjectAssignmentEntity("SUB_INT_1", 10L));
        StudentSubjectAssignmentEntity inactive = new StudentSubjectAssignmentEntity("SUB_INT_1", 11L);
        inactive.setStatus("INACTIVE");
        assignmentRepository.saveAndFlush(inactive);
    }

    @Test
    void rejectsMissingOrInvalidServiceAuthHeader() throws Exception {
        mockMvc.perform(get("/api/faculty/internal/subjects/SUB_INT_1/eligibility"))
                .andExpect(status().isForbidden());

        mockMvc.perform(get("/api/faculty/internal/subjects/SUB_INT_1/eligibility")
                        .header("X-Service-Auth", "wrong-secret"))
                .andExpect(status().isForbidden());
    }

    @Test
    void returnsSubjectEligibilityAndActiveAssignedStudentsWithValidSecret() throws Exception {
        mockMvc.perform(get("/api/faculty/internal/subjects/SUB_INT_1/eligibility")
                        .header("X-Service-Auth", SECRET))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.subjectId").value("SUB_INT_1"))
                .andExpect(jsonPath("$.subjectCode").value("CS501"))
                .andExpect(jsonPath("$.department").value("CSE"))
                .andExpect(jsonPath("$.semester").value("5"))
                .andExpect(jsonPath("$.section").value("A"))
                .andExpect(jsonPath("$.assignedStudentUserIds", hasSize(1)))
                .andExpect(jsonPath("$.assignedStudentUserIds[0]").value(10));
    }
}
