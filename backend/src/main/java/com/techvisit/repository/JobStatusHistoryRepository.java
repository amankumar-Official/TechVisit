package com.techvisit.repository;

import com.techvisit.entity.JobStatusHistory;
import java.util.Collection;
import java.util.List;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;

public interface JobStatusHistoryRepository extends JpaRepository<JobStatusHistory, Long> {

    @EntityGraph(attributePaths = {"updatedBy"})
    List<JobStatusHistory> findByJobCardIdOrderByChangedAtAscIdAsc(Long jobCardId);

    List<JobStatusHistory> findByJobCardIdAndInternalOnlyFalseOrderByChangedAtAscIdAsc(Long jobCardId);

    List<JobStatusHistory> findByJobCardIdInAndInternalOnlyFalseOrderByChangedAtAscIdAsc(Collection<Long> jobCardIds);
}
