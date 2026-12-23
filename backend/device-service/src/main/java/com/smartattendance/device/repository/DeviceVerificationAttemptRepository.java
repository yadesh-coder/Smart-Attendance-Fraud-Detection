package com.smartattendance.device.repository;

import com.smartattendance.device.entity.DeviceVerificationAttemptEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface DeviceVerificationAttemptRepository extends JpaRepository<DeviceVerificationAttemptEntity, Long> {
    List<DeviceVerificationAttemptEntity> findByStudentEmailIgnoreCaseOrderByIdDesc(String studentEmail);
}
