package com.techvisit.repository;

import com.techvisit.entity.JobCard;
import com.techvisit.enums.DeviceType;
import com.techvisit.enums.JobStatus;
import jakarta.persistence.LockModeType;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface JobCardRepository extends JpaRepository<JobCard, Long> {

    Optional<JobCard> findByJobNumber(String jobNumber);

    List<JobCard> findByCustomerId(Long customerId);
 
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT j FROM JobCard j WHERE j.jobNumber = :number AND j.customer.user.id = :userId")
    Optional<JobCard> lockOwnedBooking(@Param("number") String number, @Param("userId") Long userId);

    @EntityGraph(attributePaths = {"customer", "technician"})
    @Query("SELECT j FROM JobCard j WHERE j.id = :id")
    Optional<JobCard> findDetailById(@Param("id") Long id);

    @EntityGraph(attributePaths = {"customer", "technician"})
    @Query("SELECT j FROM JobCard j WHERE j.jobNumber = :jobNumber")
    Optional<JobCard> findDetailByJobNumber(@Param("jobNumber") String jobNumber);

    @EntityGraph(attributePaths = {"customer", "technician"})
    @Query("""
            SELECT j FROM JobCard j
            WHERE j.customer.user.id = :userId
            ORDER BY j.createdAt DESC, j.id DESC
            """)
    List<JobCard> findAllByCustomerUserIdOrderByCreatedAtDesc(@Param("userId") Long userId);

    @EntityGraph(attributePaths = {"customer", "technician"})
    @Query("SELECT j FROM JobCard j WHERE j.jobNumber = :jobNumber AND j.customer.user.id = :userId")
    Optional<JobCard> findDetailByJobNumberAndCustomerUserId(
            @Param("jobNumber") String jobNumber,
            @Param("userId") Long userId
    );

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT j FROM JobCard j WHERE j.id = :id")
    Optional<JobCard> findByIdForUpdate(@Param("id") Long id);

    @Query("""
            SELECT MAX(j.jobNumber) FROM JobCard j
            WHERE j.jobNumber LIKE :prefixPattern
              AND LENGTH(j.jobNumber) = :expectedLength
            """)
    Optional<String> findMaxValidJobNumberByPrefix(
            @Param("prefixPattern") String prefixPattern,
            @Param("expectedLength") int expectedLength
    );

    @Query("""
            SELECT j FROM JobCard j
            WHERE j.status = :status
              AND j.technician IS NULL
              AND j.visitStart >= :now
              AND (:area IS NULL OR LOWER(j.area) = LOWER(:area))
              AND (:deviceType IS NULL OR j.deviceType = :deviceType)
            ORDER BY j.visitStart ASC, j.createdAt ASC
            """)
    Page<JobCard> findAvailableOpenJobs(
            @Param("status") JobStatus status,
            @Param("now") Instant now,
            @Param("area") String area,
            @Param("deviceType") DeviceType deviceType,
            Pageable pageable
    );

    @Query("""
            SELECT COUNT(j) > 0 FROM JobCard j
            WHERE j.technician.id = :technicianId
              AND j.status IN :activeStatuses
              AND j.visitStart < :requestedEnd
              AND j.visitEnd > :requestedStart
              AND (:excludeJobId IS NULL OR j.id <> :excludeJobId)
            """)
    boolean existsOverlappingActiveVisit(
            @Param("technicianId") Long technicianId,
            @Param("activeStatuses") Collection<JobStatus> activeStatuses,
            @Param("requestedStart") Instant requestedStart,
            @Param("requestedEnd") Instant requestedEnd,
            @Param("excludeJobId") Long excludeJobId
    );

    @Query("SELECT COUNT(j) > 0 FROM JobCard j WHERE j.technician.id = :technicianId AND j.status IN :activeStatuses")
    boolean existsActiveVisitsByTechnicianId(
            @Param("technicianId") Long technicianId,
            @Param("activeStatuses") Collection<JobStatus> activeStatuses
    );

    List<JobCard> findTop20ByTechnicianIdOrderByUpdatedAtDescIdDesc(Long technicianId);

    long countByTechnicianIdAndStatusIn(Long technicianId, Collection<JobStatus> statuses);

    long countByTechnicianIdAndStatus(Long technicianId, JobStatus status);

    @Query("""
            SELECT COUNT(j) > 0 FROM JobCard j
            WHERE j.technician.id = :technicianId
              AND j.status IN :statuses
              AND (:excludeJobId IS NULL OR j.id <> :excludeJobId)
            """)
    boolean existsOtherVisitInStatusIn(
            @Param("technicianId") Long technicianId,
            @Param("statuses") Collection<JobStatus> statuses,
            @Param("excludeJobId") Long excludeJobId
    );

    @EntityGraph(attributePaths = {"customer", "technician"})
    @Query("""
            SELECT j FROM JobCard j
            LEFT JOIN j.technician t
            WHERE (:status IS NULL OR j.status = :status)
              AND (
                :expiredFilter = 0
                OR (:expiredFilter = 1 AND j.status = :openStatus AND j.technician IS NULL AND j.visitStart < :now)
                OR (:expiredFilter = 2 AND NOT (j.status = :openStatus AND j.technician IS NULL AND j.visitStart < :now))
              )
              AND (
                :search IS NULL
                OR LOWER(j.jobNumber) LIKE LOWER(CONCAT('%', :search, '%'))
                OR LOWER(j.deviceBrandModel) LIKE LOWER(CONCAT('%', :search, '%'))
                OR LOWER(j.area) LIKE LOWER(CONCAT('%', :search, '%'))
                OR LOWER(j.city) LIKE LOWER(CONCAT('%', :search, '%'))
                OR LOWER(j.contactName) LIKE LOWER(CONCAT('%', :search, '%'))
                OR LOWER(j.customer.phone) LIKE LOWER(CONCAT('%', :search, '%'))
                OR (t IS NOT NULL AND LOWER(t.fullName) LIKE LOWER(CONCAT('%', :search, '%')))
              )
            ORDER BY j.visitStart DESC, j.createdAt DESC
            """)
    Page<JobCard> findAllForAdmin(
            @Param("status") JobStatus status,
            @Param("search") String search,
            @Param("expiredFilter") int expiredFilter,
            @Param("openStatus") JobStatus openStatus,
            @Param("now") Instant now,
            Pageable pageable
    );

    @EntityGraph(attributePaths = {"customer", "technician"})
    @Query("""
            SELECT j FROM JobCard j
            WHERE j.technician.id = :technicianId
              AND (:status IS NULL OR j.status = :status)
              AND (
                :search IS NULL
                OR LOWER(j.jobNumber) LIKE LOWER(CONCAT('%', :search, '%'))
                OR LOWER(j.deviceBrandModel) LIKE LOWER(CONCAT('%', :search, '%'))
                OR LOWER(j.area) LIKE LOWER(CONCAT('%', :search, '%'))
                OR LOWER(j.city) LIKE LOWER(CONCAT('%', :search, '%'))
                OR (
                    j.status IN :activeStatuses AND (
                        LOWER(j.contactName) LIKE LOWER(CONCAT('%', :search, '%'))
                        OR LOWER(j.customer.phone) LIKE LOWER(CONCAT('%', :search, '%'))
                    )
                )
              )
            ORDER BY j.visitStart ASC, j.createdAt DESC
            """)
    Page<JobCard> findAllForTechnician(
            @Param("technicianId") Long technicianId,
            @Param("status") JobStatus status,
            @Param("search") String search,
            @Param("activeStatuses") Collection<JobStatus> activeStatuses,
            Pageable pageable
    );

    long countByStatusAndVisitStartGreaterThanEqual(JobStatus status, Instant now);

    long countByStatusAndVisitStartLessThan(JobStatus status, Instant now);

    long countByStatus(JobStatus status);

    long countByStatusIn(Collection<JobStatus> statuses);

    @Query("SELECT COUNT(j) FROM JobCard j WHERE j.status = :status AND j.completedAt >= :start AND j.completedAt < :end")
    long countByStatusAndCompletedAtWindow(
            @Param("status") JobStatus status,
            @Param("start") Instant start,
            @Param("end") Instant end
    );

    @Query("""
            SELECT COALESCE(SUM(j.totalCost), 0) FROM JobCard j
            WHERE j.status IN :closedStatuses
              AND j.estimateApprovedAt IS NOT NULL
            """)
    BigDecimal sumClosedAuthorizedRevenue(@Param("closedStatuses") Collection<JobStatus> closedStatuses);

    @Query("""
            SELECT COUNT(j) FROM JobCard j
            WHERE j.status IN :statuses
              AND j.visitStart < :requestedEnd
              AND j.visitEnd > :requestedStart
              AND (:excludeJobId IS NULL OR j.id <> :excludeJobId)
            """)
    long countOverlappingBookings(
            @Param("statuses") Collection<JobStatus> statuses,
            @Param("requestedStart") Instant requestedStart,
            @Param("requestedEnd") Instant requestedEnd,
            @Param("excludeJobId") Long excludeJobId
    );
}
