package com.techvisit.entity;

import com.techvisit.enums.ActorType;
import com.techvisit.enums.JobEventType;
import com.techvisit.enums.JobStatus;
import jakarta.persistence.CheckConstraint;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.ForeignKey;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;
import jakarta.validation.constraints.NotNull;
import java.time.Instant;
import java.util.Objects;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.Hibernate;

@Entity
@Table(
        name = "job_status_history",
        indexes = {
                @Index(name = "idx_history_job_timeline", columnList = "job_card_id, changed_at, id"),
                @Index(name = "idx_history_job_public", columnList = "job_card_id, internal_only, changed_at, id"),
                @Index(name = "idx_history_updated_by", columnList = "updated_by_id")
        },
        check = {
                @CheckConstraint(
                        name = "chk_history_event_type",
                        constraint = "event_type IN ('CREATED', 'ACCEPTED', 'RELEASED', 'RESCHEDULED', 'STATUS_CHANGED', 'QUOTE_RECORDED', 'ISSUE_UPDATED', 'PART_ADDED', 'LABOR_UPDATED', 'CLOSED', 'CANCELLED', 'TRACKING_CODE_ROTATED', 'PAYMENT_RECORDED')"
                ),
                @CheckConstraint(
                        name = "chk_history_status",
                        constraint = "status IN ('OPEN', 'ACCEPTED', 'ON_THE_WAY', 'ON_SITE', 'IN_REPAIR', 'WAITING_FOR_PARTS', 'COMPLETED', 'UNRESOLVED', 'CANCELLED')"
                ),
                @CheckConstraint(
                        name = "chk_history_actor_type",
                        constraint = "actor_type IN ('CUSTOMER', 'ADMIN', 'TECHNICIAN', 'SYSTEM')"
                )
        }
)
@Getter
@Setter
@NoArgsConstructor
public class JobStatusHistory {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @NotNull
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(
            name = "job_card_id",
            nullable = false,
            foreignKey = @ForeignKey(name = "fk_job_status_history_job_card")
    )
    private JobCard jobCard;

    @NotNull
    @Enumerated(EnumType.STRING)
    @Column(name = "event_type", nullable = false, length = 40)
    private JobEventType eventType;

    @NotNull
    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 30)
    private JobStatus status;

    @Column(name = "note", columnDefinition = "TEXT")
    private String note;

    @Column(name = "internal_only", nullable = false)
    private boolean internalOnly = false;

    @NotNull
    @Enumerated(EnumType.STRING)
    @Column(name = "actor_type", nullable = false, length = 20)
    private ActorType actorType;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(
            name = "updated_by_id",
            foreignKey = @ForeignKey(name = "fk_job_status_history_updated_by")
    )
    private User updatedBy;

    @NotNull
    @Column(name = "changed_at", nullable = false)
    private Instant changedAt;

    @PrePersist
    protected void onCreate() {
        if (this.changedAt == null) {
            this.changedAt = Instant.now();
        }
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (o == null || Hibernate.getClass(this) != Hibernate.getClass(o)) {
            return false;
        }
        JobStatusHistory other = (JobStatusHistory) o;
        return id != null && Objects.equals(id, other.id);
    }

    @Override
    public int hashCode() {
        return getClass().hashCode();
    }
}
