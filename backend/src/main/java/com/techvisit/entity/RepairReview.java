package com.techvisit.entity;

import jakarta.persistence.CheckConstraint;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.OneToOne;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.time.Instant;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

@Entity
@Table(name = "repair_reviews",
        indexes = @Index(name = "idx_review_feed", columnList = "hidden,share_comment,updated_at"),
        check = {
                @CheckConstraint(name = "chk_review_stars", constraint = "rating BETWEEN 1 AND 5"),
                @CheckConstraint(name = "chk_review_helpful_counts", constraint = "helpful_count >= 0 AND not_helpful_count >= 0")
        })
@Getter
@Setter
@NoArgsConstructor
public class RepairReview {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @OneToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "job_card_id", nullable = false, unique = true)
    private JobCard jobCard;

    @Column(nullable = false)
    private int rating;

    @Column(name = "review_text", length = 1000, nullable = false)
    private String comment;

    @Column(name = "share_comment", nullable = false)
    private boolean shareComment;

    @Column(nullable = false)
    private boolean hidden;

    @Column(name = "helpful_count", nullable = false, columnDefinition = "bigint not null default 0")
    private long helpfulCount;

    @Column(name = "not_helpful_count", nullable = false, columnDefinition = "bigint not null default 0")
    private long notHelpfulCount;

    @Column(name = "voter_votes", columnDefinition = "TEXT")
    private String voterVotesJson;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @Version
    private Long version;
}
