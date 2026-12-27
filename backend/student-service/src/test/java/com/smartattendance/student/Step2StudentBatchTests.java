package com.smartattendance.student;

import com.smartattendance.student.dto.StudentResponse;
import com.smartattendance.student.entity.DeviceEnrollmentEntity;
import com.smartattendance.student.entity.FaceEnrollmentEntity;
import com.smartattendance.student.entity.StudentEntity;
import com.smartattendance.student.repository.DeviceEnrollmentRepository;
import com.smartattendance.student.repository.FaceEnrollmentRepository;
import com.smartattendance.student.repository.StudentRepository;
import com.smartattendance.student.service.StudentService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
@ActiveProfiles("test")
class Step2StudentBatchTests {

    @Autowired
    private StudentRepository studentRepository;

    @Autowired
    private FaceEnrollmentRepository faceEnrollmentRepository;

    @Autowired
    private DeviceEnrollmentRepository deviceEnrollmentRepository;

    @Autowired
    private StudentService studentService;

    @Test
    void getAllStudentsBatchesEnrollmentFlagsAccurately() {
        deviceEnrollmentRepository.deleteAll();
        faceEnrollmentRepository.deleteAll();
        studentRepository.deleteAll();

        StudentEntity s1 = studentRepository.saveAndFlush(new StudentEntity(501L, "MIT501", "Alice", "alice@college.edu", "9999999991", "MIT", "BTech", "5", "A"));
        StudentEntity s2 = studentRepository.saveAndFlush(new StudentEntity(502L, "MIT502", "Bob", "bob@college.edu", "9999999992", "MIT", "BTech", "5", "A"));

        FaceEnrollmentEntity fe1 = new FaceEnrollmentEntity(s1.getId());
        fe1.setStatus("COMPLETED");
        faceEnrollmentRepository.saveAndFlush(fe1);

        DeviceEnrollmentEntity de1 = new DeviceEnrollmentEntity(s1.getId());
        de1.setStatus("COMPLETED");
        deviceEnrollmentRepository.saveAndFlush(de1);

        List<StudentResponse> all = studentService.getAllStudents();
        assertEquals(2, all.size());
        StudentResponse r1 = all.stream().filter(r -> r.getUserId().equals(501L)).findFirst().orElseThrow();
        StudentResponse r2 = all.stream().filter(r -> r.getUserId().equals(502L)).findFirst().orElseThrow();
        assertEquals(Boolean.TRUE, r1.getFaceRegistered());
        assertEquals(Boolean.TRUE, r1.getDeviceRegistered());
        assertEquals(Boolean.FALSE, r2.getFaceRegistered());
        assertEquals(Boolean.FALSE, r2.getDeviceRegistered());

        List<StudentEntity> active = studentService.getActiveStudentsForEligibility(List.of(501L));
        assertEquals(1, active.size());
        assertEquals(501L, active.get(0).getUserId());
    }
}
