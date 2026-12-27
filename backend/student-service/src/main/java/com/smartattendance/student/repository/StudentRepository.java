package com.smartattendance.student.repository;

import com.smartattendance.student.entity.StudentEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

@Repository
public interface StudentRepository extends JpaRepository<StudentEntity, Long> {
    Optional<StudentEntity> findByEmailIgnoreCase(String email);
    Optional<StudentEntity> findByStudentIdIgnoreCase(String studentId);
    Optional<StudentEntity> findByUserId(Long userId);
    List<StudentEntity> findByStatusIgnoreCase(String status);
    List<StudentEntity> findByUserIdInAndStatusIgnoreCase(Collection<Long> userIds, String status);
    boolean existsByEmailIgnoreCase(String email);
    boolean existsByStudentIdIgnoreCase(String studentId);
}
