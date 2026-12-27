package com.smartattendance.faculty.repository;

import com.smartattendance.faculty.entity.AdminActivityEntity;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface AdminActivityRepository extends JpaRepository<AdminActivityEntity, Long> {
    List<AdminActivityEntity> findAllByOrderByCreatedAtDescIdDesc(Pageable pageable);
}
