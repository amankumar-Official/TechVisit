package com.techvisit.entity;

import jakarta.persistence.CheckConstraint;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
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
import jakarta.persistence.UniqueConstraint;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.Objects;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.Hibernate;

@Entity
@Table(
        name = "job_card_parts",
        uniqueConstraints = @UniqueConstraint(
                name = "uk_job_card_parts_req_key",
                columnNames = {"job_card_id", "request_key"}
        ),
        indexes = {
                @Index(name = "idx_job_card_parts_job", columnList = "job_card_id, added_at, id"),
                @Index(name = "idx_job_card_parts_part", columnList = "spare_part_id")
        },
        check = {
                @CheckConstraint(name = "chk_job_card_parts_qty", constraint = "quantity_used > 0"),
                @CheckConstraint(name = "chk_job_card_parts_price", constraint = "unit_price_at_use >= 0")
        }
)
@Getter
@Setter
@NoArgsConstructor
public class JobCardPart {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @NotNull
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(
            name = "job_card_id",
            nullable = false,
            foreignKey = @ForeignKey(name = "fk_job_card_parts_job_card")
    )
    private JobCard jobCard;

    @NotNull
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(
            name = "spare_part_id",
            nullable = false,
            foreignKey = @ForeignKey(name = "fk_job_card_parts_spare_part")
    )
    private SparePart sparePart;

    @Positive
    @Column(name = "quantity_used", nullable = false)
    private int quantityUsed;

    @NotNull
    @DecimalMin("0.00")
    @Column(name = "unit_price_at_use", nullable = false, precision = 14, scale = 2)
    private BigDecimal unitPriceAtUse;

    @NotBlank
    @Size(max = 150)
    @Column(name = "part_name_at_use", nullable = false, length = 150)
    private String partNameAtUse;

    @NotBlank
    @Size(max = 64)
    @Column(name = "sku_at_use", nullable = false, length = 64)
    private String skuAtUse;

    @NotNull
    @Column(name = "added_at", nullable = false)
    private Instant addedAt;

    @NotBlank
    @Size(max = 64)
    @Column(name = "request_key", nullable = false, length = 64)
    private String requestKey;

    @PrePersist
    protected void onCreate() {
        if (this.addedAt == null) {
            this.addedAt = Instant.now();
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
        JobCardPart other = (JobCardPart) o;
        return id != null && Objects.equals(id, other.id);
    }

    @Override
    public int hashCode() {
        return getClass().hashCode();
    }
}
