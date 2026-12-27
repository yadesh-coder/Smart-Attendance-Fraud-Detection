package com.smartattendance.faculty;

import com.smartattendance.faculty.entity.FacultyEntity;
import com.smartattendance.faculty.entity.SubjectEntity;
import com.smartattendance.faculty.repository.AdminActivityRepository;
import com.smartattendance.faculty.repository.FacultyRepository;
import com.smartattendance.faculty.repository.SubjectRepository;
import com.smartattendance.faculty.repository.SystemSettingRepository;
import com.smartattendance.faculty.service.AuthServiceClient;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import java.nio.charset.StandardCharsets;
import java.util.Date;

import static org.hamcrest.Matchers.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class Phase3MFeatureTests {

    private static final String JWT_SECRET = "smart_attendance_fraud_detection_jwt_secret_key_32bytes_minimum";
    private static final String INTERNAL_SECRET = "test-internal-service-secret";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private FacultyRepository facultyRepository;

    @Autowired
    private SubjectRepository subjectRepository;

    @Autowired
    private AdminActivityRepository activityRepository;

    @Autowired
    private SystemSettingRepository settingRepository;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @MockBean
    private AuthServiceClient authServiceClient;

    private String adminToken;
    private String facultyToken;
    private String studentToken;
    private FacultyEntity faculty1;
    private FacultyEntity faculty2;

    @BeforeEach
    void setUp() {
        activityRepository.deleteAll();
        settingRepository.deleteAll();
        subjectRepository.deleteAll();
        facultyRepository.deleteAll();

        adminToken = "Bearer " + token("1", "admin@college.edu", "ADMIN");
        facultyToken = "Bearer " + token("20", "prof.alpha@college.edu", "FACULTY");
        studentToken = "Bearer " + token("30", "stu1@college.edu", "STUDENT");

        faculty1 = facultyRepository.save(new FacultyEntity(20L, "EMP020", "Dr. Alpha One", "prof.alpha@college.edu", "9876543210", "IT", "Associate Professor", "ACTIVE"));
        faculty2 = facultyRepository.save(new FacultyEntity(21L, "EMP021", "Dr. Beta Two", "prof.beta@college.edu", "9876543211", "CSE", "Professor", "ACTIVE"));

        Mockito.when(authServiceClient.createAuthUser(anyString(), anyString(), anyString(), anyString()))
                .thenReturn(99L);

        // Recreate isolated cross-schema tables in H2 for student/device enrollment tests
        jdbcTemplate.execute("CREATE SCHEMA IF NOT EXISTS attendance_student_db");
        jdbcTemplate.execute("CREATE SCHEMA IF NOT EXISTS attendance_device_db");
        jdbcTemplate.execute("DROP TABLE IF EXISTS attendance_student_db.face_enrollments");
        jdbcTemplate.execute("DROP TABLE IF EXISTS attendance_student_db.students");
        jdbcTemplate.execute("DROP TABLE IF EXISTS attendance_device_db.device_enrollments");

        jdbcTemplate.execute("""
                CREATE TABLE attendance_student_db.students (
                    id BIGINT PRIMARY KEY,
                    user_id BIGINT,
                    student_id VARCHAR(50),
                    full_name VARCHAR(150),
                    email VARCHAR(150),
                    phone VARCHAR(30),
                    department VARCHAR(120),
                    course VARCHAR(80),
                    academic_year VARCHAR(20),
                    section VARCHAR(10),
                    status VARCHAR(30),
                    enrollment_status VARCHAR(30),
                    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
                    updated_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
                )
                """);
        jdbcTemplate.execute("""
                CREATE TABLE attendance_student_db.face_enrollments (
                    id BIGINT PRIMARY KEY,
                    student_id BIGINT,
                    status VARCHAR(30),
                    template_reference VARCHAR(1000)
                )
                """);
        jdbcTemplate.execute("""
                CREATE TABLE attendance_device_db.device_enrollments (
                    id BIGINT PRIMARY KEY,
                    student_email VARCHAR(150),
                    device_fingerprint_hash VARCHAR(255),
                    status VARCHAR(30)
                )
                """);

        // Student 101: valid face + active device
        jdbcTemplate.update("INSERT INTO attendance_student_db.students (id,user_id,student_id,full_name,email,phone,department,course,academic_year,section,status,enrollment_status) VALUES (101,301,'2024IT101','Alice Student','alice@college.edu','9991112222','IT','B.Tech','5','A','ACTIVE','COMPLETED')");
        jdbcTemplate.update("INSERT INTO attendance_student_db.face_enrollments (id,student_id,status,template_reference) VALUES (1,101,'COMPLETED','[0.1,0.2]')");
        jdbcTemplate.update("INSERT INTO attendance_device_db.device_enrollments (id,student_email,device_fingerprint_hash,status) VALUES (1,'alice@college.edu','dev_v1_abc123','COMPLETED')");

        // Student 102: enrollment_status=COMPLETED in students table, BUT device was reset (RESET_REQUIRED) and face template is empty
        jdbcTemplate.update("INSERT INTO attendance_student_db.students (id,user_id,student_id,full_name,email,phone,department,course,academic_year,section,status,enrollment_status) VALUES (102,302,'2024IT102','Bob Reset','bob@college.edu','9991113333','IT','B.Tech','5','B','ACTIVE','COMPLETED')");
        jdbcTemplate.update("INSERT INTO attendance_student_db.face_enrollments (id,student_id,status,template_reference) VALUES (2,102,'COMPLETED','   ')");
        jdbcTemplate.update("INSERT INTO attendance_device_db.device_enrollments (id,student_email,device_fingerprint_hash,status) VALUES (2,'bob@college.edu','RESET_PENDING_xyz','RESET_REQUIRED')");

        // Student 103: pending (no face or device rows)
        jdbcTemplate.update("INSERT INTO attendance_student_db.students (id,user_id,student_id,full_name,email,phone,department,course,academic_year,section,status,enrollment_status) VALUES (103,303,'2024IT103','Carol Pending','carol@college.edu',NULL,'CSE','B.Tech','3','C','ACTIVE','PENDING')");
    }

    private String token(String userId, String email, String role) {
        return io.jsonwebtoken.Jwts.builder()
                .subject(email)
                .claim("userId", userId)
                .claim("role", role)
                .expiration(new Date(System.currentTimeMillis() + 3600000))
                .signWith(io.jsonwebtoken.security.Keys.hmacShaKeyFor(JWT_SECRET.getBytes(StandardCharsets.UTF_8)))
                .compact();
    }

    @Test
    void feature1And6_AdminStudentsListAndDetailsExposeRealEnrollmentFlags() throws Exception {
        mockMvc.perform(get("/api/admin/students").header("Authorization", adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(3)))
                // Ordered by id DESC -> 103, 102, 101
                .andExpect(jsonPath("$[0].id", is(103)))
                .andExpect(jsonPath("$[0].faceRegistered", is(false)))
                .andExpect(jsonPath("$[0].deviceRegistered", is(false)))
                .andExpect(jsonPath("$[1].id", is(102)))
                .andExpect(jsonPath("$[1].faceRegistered", is(false)))
                .andExpect(jsonPath("$[1].deviceRegistered", is(false)))
                .andExpect(jsonPath("$[1].deviceEnrollmentStatus", is("RESET_REQUIRED")))
                .andExpect(jsonPath("$[2].id", is(101)))
                .andExpect(jsonPath("$[2].faceRegistered", is(true)))
                .andExpect(jsonPath("$[2].deviceRegistered", is(true)))
                .andExpect(jsonPath("$[2].templateReference").doesNotExist())
                .andExpect(jsonPath("$[2].deviceFingerprintHash").doesNotExist());

        mockMvc.perform(get("/api/admin/students/101").header("Authorization", adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.studentId", is("2024IT101")))
                .andExpect(jsonPath("$.faceRegistered", is(true)))
                .andExpect(jsonPath("$.deviceRegistered", is(true)))
                .andExpect(jsonPath("$.passwordHash").doesNotExist())
                .andExpect(jsonPath("$.templateReference").doesNotExist())
                .andExpect(jsonPath("$.deviceFingerprintHash").doesNotExist());

        mockMvc.perform(get("/api/admin/students/99999").header("Authorization", adminToken))
                .andExpect(status().isNotFound());

        mockMvc.perform(get("/api/admin/students/not-a-number").header("Authorization", adminToken))
                .andExpect(status().isBadRequest());

        mockMvc.perform(get("/api/admin/students/101"))
                .andExpect(status().isUnauthorized());

        mockMvc.perform(get("/api/admin/students/101").header("Authorization", studentToken))
                .andExpect(status().isForbidden());

        mockMvc.perform(get("/api/admin/students/101").header("Authorization", facultyToken))
                .andExpect(status().isForbidden());
    }

    @Test
    void feature6_UnavailableDeviceSchemaReturnsNullInsteadOfFalse() throws Exception {
        jdbcTemplate.execute("DROP TABLE IF EXISTS attendance_device_db.device_enrollments");

        mockMvc.perform(get("/api/admin/students/101").header("Authorization", adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.faceRegistered", is(true)))
                .andExpect(jsonPath("$.deviceRegistered").value(nullValue()))
                .andExpect(jsonPath("$.deviceEnrollmentStatus", is("UNAVAILABLE")));
    }

    @Test
    void feature2_FacultyUpdatesOwnProfileOnlyPermittedFields() throws Exception {
        String payload = """
                {
                    "name": "Dr. Alpha Updated",
                    "phone": "+91 9876500000",
                    "email": "hacked@evil.edu",
                    "role": "ADMIN",
                    "employeeId": "FAKE999",
                    "department": "HACKED",
                    "status": "SUSPENDED"
                }
                """;

        mockMvc.perform(put("/api/faculty/profile")
                        .header("Authorization", facultyToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payload))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.fullName", is("Dr. Alpha Updated")))
                .andExpect(jsonPath("$.phone", is("+91 9876500000")))
                .andExpect(jsonPath("$.email", is("prof.alpha@college.edu")))
                .andExpect(jsonPath("$.employeeId", is("EMP020")))
                .andExpect(jsonPath("$.department", is("IT")))
                .andExpect(jsonPath("$.status", is("ACTIVE")));

        Mockito.verify(authServiceClient).updateAuthUser(eq("prof.alpha@college.edu"), eq("Dr. Alpha Updated"), eq(facultyToken));

        mockMvc.perform(put("/api/faculty/profile")
                        .header("Authorization", facultyToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\": \"   \", \"phone\": \"123456\"}"))
                .andExpect(status().isBadRequest());

        mockMvc.perform(put("/api/faculty/profile")
                        .header("Authorization", facultyToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\": \"Valid Name\", \"phone\": \"abc-invalid!!\"}"))
                .andExpect(status().isBadRequest());

        mockMvc.perform(put("/api/faculty/profile")
                        .header("Authorization", studentToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\": \"Nope\"}"))
                .andExpect(status().isForbidden());

        mockMvc.perform(put("/api/faculty/profile")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\": \"Nope\"}"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void feature3And4_PersistentAdminSettingsAndActivities() throws Exception {
        // Defaults return canonical faceRecognitionThreshold=0.82
        mockMvc.perform(get("/api/admin/settings").header("Authorization", adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.geoFencingRadiusMeters", is(50)))
                .andExpect(jsonPath("$.faceRecognitionThreshold", is(0.82)))
                .andExpect(jsonPath("$.qrCodeValiditySeconds", is(30)))
                .andExpect(jsonPath("$.version", is(0)));

        // Reject unknown key and invalid range
        mockMvc.perform(put("/api/admin/settings")
                        .header("Authorization", adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"unknownKey\": 123}"))
                .andExpect(status().isBadRequest());

        mockMvc.perform(put("/api/admin/settings")
                        .header("Authorization", adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"faceRecognitionThreshold\": 0.10}"))
                .andExpect(status().isBadRequest());

        // Persist valid update
        mockMvc.perform(put("/api/admin/settings")
                        .header("Authorization", adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"geoFencingRadiusMeters\": 75, \"faceRecognitionThreshold\": 0.85, \"qrCodeValiditySeconds\": 45, \"requireDeviceVerification\": true, \"allowProxyAppeal\": false, \"notifyOnCriticalFraud\": true, \"version\": 0}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.geoFencingRadiusMeters", is(75)))
                .andExpect(jsonPath("$.faceRecognitionThreshold", is(0.85)))
                .andExpect(jsonPath("$.qrCodeValiditySeconds", is(45)))
                .andExpect(jsonPath("$.allowProxyAppeal", is(false)));

        // Stale version conflict -> 409
        mockMvc.perform(put("/api/admin/settings")
                        .header("Authorization", adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"geoFencingRadiusMeters\": 90, \"version\": 999}"))
                .andExpect(status().isConflict());

        // Re-read confirms persistence
        assertEquals("75", settingRepository.findBySettingKey("geoFencingRadiusMeters").orElseThrow().getSettingValue());
        assertEquals("0.85", settingRepository.findBySettingKey("faceRecognitionThreshold").orElseThrow().getSettingValue());

        // Trigger a faculty status update and verify persistent activity log ordering
        mockMvc.perform(put("/api/admin/faculty/" + faculty2.getId())
                        .header("Authorization", adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\": \"INACTIVE\"}"))
                .andExpect(status().isOk());

        mockMvc.perform(get("/api/admin/activities?page=0&size=10").header("Authorization", adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(2)))
                .andExpect(jsonPath("$[0].actionType", is("FACULTY_STATUS_CHANGED")))
                .andExpect(jsonPath("$[0].actorEmail", is("admin@college.edu")))
                .andExpect(jsonPath("$[1].actionType", is("SETTINGS_UPDATED")))
                .andExpect(jsonPath("$[1].target", containsString("geoFencingRadiusMeters=50->75")));

        mockMvc.perform(get("/api/admin/activities").header("Authorization", facultyToken))
                .andExpect(status().isForbidden());
    }

    @Test
    void feature5_AssignedSubjectsCountCountsOnlyActiveSubjects() throws Exception {
        subjectRepository.save(new SubjectEntity("SUB_A1", "IT501", "Networks", "IT", "B.Tech", "2026", "5", "A", 20L));
        SubjectEntity s2 = new SubjectEntity("SUB_A2", "IT502", "Security", "IT", "B.Tech", "2026", "5", "A", 20L);
        s2.setStatus("ACTIVE");
        subjectRepository.save(s2);
        SubjectEntity inactive = new SubjectEntity("SUB_A3", "IT503", "Archived", "IT", "B.Tech", "2025", "5", "A", 20L);
        inactive.setStatus("INACTIVE");
        subjectRepository.save(inactive);

        mockMvc.perform(get("/api/admin/faculty").header("Authorization", adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.userId==20)].assignedSubjectsCount", contains(2)))
                .andExpect(jsonPath("$[?(@.userId==21)].assignedSubjectsCount", contains(0)));

        mockMvc.perform(get("/api/admin/faculty/" + faculty1.getId()).header("Authorization", adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.assignedSubjectsCount", is(2)));

        mockMvc.perform(get("/api/admin/faculty/" + faculty2.getId()).header("Authorization", adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.assignedSubjectsCount", is(0)));
    }

    @Test
    void feature7_InternalFacultyNamesEndpointProtectedAndBatched() throws Exception {
        mockMvc.perform(post("/api/faculty/internal/faculty/names")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"userIds\":[20,21]}"))
                .andExpect(status().isForbidden());

        mockMvc.perform(post("/api/faculty/internal/faculty/names")
                        .header("X-Service-Auth", INTERNAL_SECRET)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"userIds\":[20,21,999]}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.['20']", is("Dr. Alpha One")))
                .andExpect(jsonPath("$.['21']", is("Dr. Beta Two")))
                .andExpect(jsonPath("$.['999']").doesNotExist());

        // Internal settings endpoint protection & response
        mockMvc.perform(get("/api/faculty/internal/settings"))
                .andExpect(status().isForbidden());

        mockMvc.perform(get("/api/faculty/internal/settings")
                        .header("X-Service-Auth", INTERNAL_SECRET))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.geoFencingRadiusMeters", is(50)))
                .andExpect(jsonPath("$.faceRecognitionThreshold", is(0.82)));
    }
}
