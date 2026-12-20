package com.techvisit.entity;

import com.techvisit.enums.DeviceType;
import com.techvisit.enums.JobStatus;
import com.techvisit.enums.QuoteDecision;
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
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import jakarta.persistence.Version;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.Hibernate;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

@Entity
@Table(
        name = "job_cards",
        uniqueConstraints = @UniqueConstraint(name = "uk_job_cards_job_number", columnNames = "job_number"),
        indexes = {
                @Index(name = "idx_job_cards_open_queue", columnList = "status, city, area, visit_start, created_at"),
                @Index(name = "idx_job_cards_tech_visit", columnList = "technician_id, visit_start, visit_end"),
                @Index(name = "idx_job_cards_tech_status", columnList = "technician_id, status, visit_start"),
                @Index(name = "idx_job_cards_status_visit", columnList = "status, visit_start"),
                @Index(name = "idx_job_cards_status_completed", columnList = "status, completed_at"),
                @Index(name = "idx_job_cards_customer", columnList = "customer_id")
        },
        check = {
                @CheckConstraint(name = "chk_job_cards_device_type", constraint = "device_type IN ('MOBILE', 'LAPTOP', 'TABLET', 'OTHER')"),
                @CheckConstraint(name = "chk_job_cards_status", constraint = "status IN ('OPEN', 'ACCEPTED', 'ON_THE_WAY', 'ON_SITE', 'IN_REPAIR', 'WAITING_FOR_PARTS', 'COMPLETED', 'UNRESOLVED', 'CANCELLED')"),
                @CheckConstraint(name = "chk_job_cards_estimate_decision", constraint = "estimate_decision IS NULL OR estimate_decision IN ('APPROVED', 'DECLINED')"),
                @CheckConstraint(name = "chk_job_cards_visit_window", constraint = "visit_end > visit_start"),
                @CheckConstraint(name = "chk_job_cards_estimated_cost", constraint = "estimated_cost IS NULL OR estimated_cost >= 0"),
                @CheckConstraint(name = "chk_job_cards_labor_charge", constraint = "labor_charge >= 0"),
                @CheckConstraint(name = "chk_job_cards_tax_percent", constraint = "tax_percent >= 0 AND tax_percent <= 100"),
                @CheckConstraint(name = "chk_job_cards_advance_paid", constraint = "advance_paid >= 0"),
                @CheckConstraint(name = "chk_job_cards_total_cost", constraint = "total_cost >= 0")
        }
)
@Getter
@Setter
@NoArgsConstructor
public class JobCard {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @NotBlank
    @Size(max = 20)
    @Column(name = "job_number", nullable = false, length = 20)
    private String jobNumber;

    @NotNull
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(
            name = "customer_id",
            nullable = false,
            foreignKey = @ForeignKey(name = "fk_job_cards_customer")
    )
    private Customer customer;

    @NotBlank
    @Size(max = 120)
    @Column(name = "contact_name", nullable = false, length = 120)
    private String contactName;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(
            name = "technician_id",
            foreignKey = @ForeignKey(name = "fk_job_cards_technician")
    )
    private User technician;

    @NotNull
    @Enumerated(EnumType.STRING)
    @Column(name = "device_type", nullable = false, length = 20)
    private DeviceType deviceType;

    @NotBlank
    @Size(max = 150)
    @Column(name = "device_brand_model", nullable = false, length = 150)
    private String deviceBrandModel;

    @Size(max = 80)
    @Column(name = "serial_or_imei", length = 80)
    private String serialOrImei;

    @NotEmpty
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "reported_issues", nullable = false, columnDefinition = "JSON")
    private List<@Valid ReportedIssue> reportedIssues = new ArrayList<>();

    @NotBlank
    @Size(max = 100)
    @Column(name = "area", nullable = false, length = 100)
    private String area;

    @NotBlank
    @Size(max = 100)
    @Column(name = "city", nullable = false, length = 100)
    private String city;

    @NotBlank
    @Size(max = 20)
    @Column(name = "postal_code", nullable = false, length = 20)
    private String postalCode;

    @NotBlank
    @Size(max = 255)
    @Column(name = "address_line", nullable = false, length = 255)
    private String addressLine;

    @Size(max = 500)
    @Column(name = "visit_instructions", length = 500)
    private String visitInstructions;

    @NotNull
    @Column(name = "visit_start", nullable = false)
    private Instant visitStart;

    @NotNull
    @Column(name = "visit_end", nullable = false)
    private Instant visitEnd;

    @NotNull
    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 30)
    private JobStatus status = JobStatus.OPEN;

    @Column(name = "accepted_at")
    private Instant acceptedAt;

    @Column(name = "first_departed_at")
    private Instant firstDepartedAt;

    @Column(name = "completed_at")
    private Instant completedAt;

    @Column(name = "diagnosis", columnDefinition = "TEXT")
    private String diagnosis;

    @DecimalMin("0.00")
    @Column(name = "estimated_cost", precision = 14, scale = 2)
    private BigDecimal estimatedCost;

    @Column(name = "estimate_approved_at")
    private Instant estimateApprovedAt;

    @Enumerated(EnumType.STRING)
    @Column(name = "estimate_decision", length = 20)
    private QuoteDecision estimateDecision;

    @NotNull
    @DecimalMin("0.00")
    @Column(name = "labor_charge", nullable = false, precision = 14, scale = 2)
    private BigDecimal laborCharge = BigDecimal.ZERO.setScale(2);

    @NotNull
    @DecimalMin("0.00")
    @DecimalMax("100.00")
    @Column(name = "tax_percent", nullable = false, precision = 5, scale = 2)
    private BigDecimal taxPercent = new BigDecimal("18.00");

    @NotNull
    @DecimalMin("0.00")
    @Column(name = "advance_paid", nullable = false, precision = 14, scale = 2)
    private BigDecimal advancePaid = BigDecimal.ZERO.setScale(2);

    @NotNull
    @DecimalMin("0.00")
    @Column(name = "total_cost", nullable = false, precision = 14, scale = 2)
    private BigDecimal totalCost = BigDecimal.ZERO.setScale(2);

    @Column(name = "closing_summary", columnDefinition = "TEXT")
    private String closingSummary;

    @NotBlank
    @Size(max = 128)
    @Column(name = "tracking_code_hash", nullable = false, length = 128)
    private String trackingCodeHash;

    @Size(max = 255)
    @Column(name = "tracking_code_encrypted", length = 255)
    private String trackingCodeEncrypted;

    @Size(max = 128)
    @Column(name = "quote_otp_hash", length = 128)
    private String quoteOtpHash;

    @Size(max = 255)
    @Column(name = "quote_otp_encrypted", length = 255)
    private String quoteOtpEncrypted;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @Version
    @Column(name = "version", nullable = false)
    private Long version;

    public void setReportedIssues(List<ReportedIssue> reportedIssues) {
        this.reportedIssues = reportedIssues == null ? new ArrayList<>() : new ArrayList<>(reportedIssues);
    }

    @PrePersist
    protected void onCreate() {
        Instant now = Instant.now();
        if (this.createdAt == null) {
            this.createdAt = now;
        }
        if (this.updatedAt == null) {
            this.updatedAt = this.createdAt;
        }
    }

    @PreUpdate
    protected void onUpdate() {
        if (this.updatedAt == null) {
            this.updatedAt = Instant.now();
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
        JobCard other = (JobCard) o;
        return id != null && Objects.equals(id, other.id);
    }

    @Override
    public int hashCode() {
        return getClass().hashCode();
    }
}
