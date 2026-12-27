package com.smartattendance.student;

import com.smartattendance.student.entity.StudentEntity;
import com.smartattendance.student.repository.StudentRepository;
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
class InternalStudentControllerTests {

    private static final String SECRET = "test-internal-service-secret";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private StudentRepository studentRepository;

    @BeforeEach
    void setUp() {
        studentRepository.deleteAll();

        studentRepository.saveAndFlush(new StudentEntity(10L, "STU-10", "Eligible One", "s10@test.local", "100", "CSE", "B.Tech", "5", "A"));
        studentRepository.saveAndFlush(new StudentEntity(11L, "STU-11", "Other Dept", "s11@test.local", "101", "ECE", "B.Tech", "5", "A"));
        StudentEntity inactive = new StudentEntity(12L, "STU-12", "Inactive One", "s12@test.local", "102", "CSE", "B.Tech", "5", "A");
        inactive.setStatus("INACTIVE");
        studentRepository.saveAndFlush(inactive);
    }

    @Test
    void rejectsMissingOrWrongServiceAuthHeader() throws Exception {
        mockMvc.perform(get("/api/student/internal/eligible-students"))
                .andExpect(status().isForbidden());

        mockMvc.perform(get("/api/student/internal/eligible-students")
                        .header("X-Service-Auth", "invalid-secret"))
                .andExpect(status().isForbidden());
    }

    @Test
    void filtersActiveStudentsByDeptSemSecAndByExplicitIds() throws Exception {
        mockMvc.perform(get("/api/student/internal/eligible-students")
                        .header("X-Service-Auth", SECRET)
                        .param("department", "CSE")
                        .param("semester", "5")
                        .param("section", "A"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].userId").value(10));

        mockMvc.perform(get("/api/student/internal/eligible-students")
                        .header("X-Service-Auth", SECRET)
                        .param("studentUserIds", "10,11,12"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(2)))
                .andExpect(jsonPath("$[0].userId").value(10))
                .andExpect(jsonPath("$[1].userId").value(11));
    }
}
