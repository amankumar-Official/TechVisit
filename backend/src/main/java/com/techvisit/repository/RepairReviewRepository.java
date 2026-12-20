package com.techvisit.repository;

import com.techvisit.entity.RepairReview;
import jakarta.persistence.LockModeType;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface RepairReviewRepository extends JpaRepository<RepairReview, Long> {
    Optional<RepairReview> findByJobCardId(Long id);
    List<RepairReview> findByJobCardIdIn(Collection<Long> ids);

    @EntityGraph(attributePaths = {"jobCard", "jobCard.customer"})
    List<RepairReview> findTop6ByHiddenFalseAndShareCommentTrueOrderByUpdatedAtDescIdDesc();

    @EntityGraph(attributePaths = {"jobCard", "jobCard.customer"})
    List<RepairReview> findAllByJobCardTechnicianIdAndHiddenFalseOrderByUpdatedAtDescIdDesc(Long technicianId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
            select r from RepairReview r
            join fetch r.jobCard j
            join fetch j.customer
            where r.id = :id and r.hidden = false and r.shareComment = true
            """)
    Optional<RepairReview> findPublicByIdForUpdate(@Param("id") Long id);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            update RepairReview r
            set r.helpfulCount = :helpfulCount,
                r.notHelpfulCount = :notHelpfulCount,
                r.voterVotesJson = :voterVotesJson
            where r.id = :id
            """)
    void updateVotes(
            @Param("id") Long id,
            @Param("helpfulCount") long helpfulCount,
            @Param("notHelpfulCount") long notHelpfulCount,
            @Param("voterVotesJson") String voterVotesJson
    );

    interface Summary {
        Long getTechnicianId();
        Double getAverageRating();
        Long getReviewCount();
    }

    @Query("""
            select r.jobCard.technician.id as technicianId, avg(r.rating) as averageRating, count(r) as reviewCount
            from RepairReview r
            where r.hidden = false and r.jobCard.technician.id in :ids
            group by r.jobCard.technician.id
            """)
    List<Summary> summarize(@Param("ids") Collection<Long> ids);
}
