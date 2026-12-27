package com.smartattendance.attendance.repository;

import com.smartattendance.attendance.entity.AttendanceSessionEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

@Repository
public interface AttendanceSessionRepository extends JpaRepository<AttendanceSessionEntity, Long> {
    Optional<AttendanceSessionEntity> findBySessionId(String sessionId);
    List<AttendanceSessionEntity> findBySessionIdIn(Collection<String> sessionIds);
    Optional<AttendanceSessionEntity> findByAttendanceCode(String attendanceCode);
    Optional<AttendanceSessionEntity> findTopByQrTokenHashOrderByIdDesc(String qrTokenHash);
    Optional<AttendanceSessionEntity> findTopByAttendanceCodeAndStatusInOrderByIdDesc(String attendanceCode, List<String> statuses);
    List<AttendanceSessionEntity> findByFacultyUserId(Long facultyUserId);
    List<AttendanceSessionEntity> findByStatus(String status);
    List<AttendanceSessionEntity> findByStatusIn(List<String> statuses);
    List<AttendanceSessionEntity> findByStatusInAndUpdatedAtAfter(List<String> statuses, LocalDateTime updatedAfter);
    List<AttendanceSessionEntity> findByFacultyUserIdAndSubjectIdAndSessionDateAndStartTimeAndEndTimeAndStatusIn(
            Long facultyUserId, String subjectId, String sessionDate, String startTime, String endTime, List<String> statuses);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("UPDATE AttendanceSessionEntity s SET s.status = 'CLOSED', s.updatedAt = :now " +
           "WHERE s.id = :id AND s.status IN ('LIVE', 'ACTIVE', 'CREATED')")
    int closeSessionIfActive(@Param("id") Long id, @Param("now") LocalDateTime now);
}
