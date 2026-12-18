package com.techvisit.repository;

import com.techvisit.entity.JobCardPart;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;

public interface JobCardPartRepository extends JpaRepository<JobCardPart, Long> {

    @EntityGraph(attributePaths = {"sparePart"})
    List<JobCardPart> findByJobCardIdOrderByAddedAtAscIdAsc(Long jobCardId);

    @EntityGraph(attributePaths = {"sparePart"})
    List<JobCardPart> findByJobCardIdInOrderByAddedAtAscIdAsc(Collection<Long> jobCardIds);

    Optional<JobCardPart> findByJobCardIdAndRequestKey(Long jobCardId, String requestKey);
}
