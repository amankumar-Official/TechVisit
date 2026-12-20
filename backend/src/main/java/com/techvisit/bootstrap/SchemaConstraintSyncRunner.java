package com.techvisit.bootstrap;

import com.techvisit.security.TrackingCodeCipher;
import com.techvisit.util.TrackingCodeUtils;
import java.util.List;
import java.util.Locale;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.annotation.Order;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * Ensures pre-existing MySQL {@code users.role} ENUM definition and {@code chk_users_role}
 * check constraint include {@code CUSTOMER} when running with {@code hibernate.ddl-auto=update}.
 */
@Slf4j
@Component
@Order(0)
@RequiredArgsConstructor
public class SchemaConstraintSyncRunner implements ApplicationRunner {

    private final JdbcTemplate jdbcTemplate;
    private final TrackingCodeCipher trackingCodeCipher;

    @Override
    public void run(ApplicationArguments args) {
        syncRoleCheckConstraint();
        syncRoleColumnEnum();
        syncHistoryEventTypeCheckConstraint();
        syncHistoryEventTypeColumnEnum();
        publishAllExistingReviews();
        backfillMissingQuoteOtps();
    }

    private void syncHistoryEventTypeCheckConstraint() {
        List<String> clauses = jdbcTemplate.queryForList(
                """
                        SELECT CHECK_CLAUSE
                        FROM information_schema.CHECK_CONSTRAINTS
                        WHERE CONSTRAINT_SCHEMA = DATABASE()
                          AND CONSTRAINT_NAME = 'chk_history_event_type'
                        """,
                String.class
        );
        if (clauses.isEmpty()) {
            return;
        }
        String clause = clauses.getFirst();
        if (clause != null && clause.contains("PAYMENT_RECORDED")) {
            return;
        }
        jdbcTemplate.execute("ALTER TABLE job_status_history DROP CHECK chk_history_event_type");
        jdbcTemplate.execute(
                "ALTER TABLE job_status_history ADD CONSTRAINT chk_history_event_type CHECK (event_type IN ('CREATED', 'ACCEPTED', 'RELEASED', 'RESCHEDULED', 'STATUS_CHANGED', 'QUOTE_RECORDED', 'ISSUE_UPDATED', 'PART_ADDED', 'LABOR_UPDATED', 'CLOSED', 'CANCELLED', 'TRACKING_CODE_ROTATED', 'PAYMENT_RECORDED'))"
        );
        log.info("Updated MySQL check constraint chk_history_event_type to allow PAYMENT_RECORDED.");
    }

    private void syncHistoryEventTypeColumnEnum() {
        List<String> columnTypes = jdbcTemplate.queryForList(
                """
                        SELECT COLUMN_TYPE
                        FROM information_schema.COLUMNS
                        WHERE TABLE_SCHEMA = DATABASE()
                          AND TABLE_NAME = 'job_status_history'
                          AND COLUMN_NAME = 'event_type'
                        """,
                String.class
        );
        if (columnTypes.isEmpty()) {
            return;
        }
        String columnType = columnTypes.getFirst();
        if (columnType == null
                || !columnType.toLowerCase(Locale.ROOT).startsWith("enum(")
                || columnType.contains("PAYMENT_RECORDED")) {
            return;
        }
        jdbcTemplate.execute(
                "ALTER TABLE job_status_history MODIFY COLUMN event_type ENUM('CREATED', 'ACCEPTED', 'RELEASED', 'RESCHEDULED', 'STATUS_CHANGED', 'QUOTE_RECORDED', 'ISSUE_UPDATED', 'PART_ADDED', 'LABOR_UPDATED', 'CLOSED', 'CANCELLED', 'TRACKING_CODE_ROTATED', 'PAYMENT_RECORDED') NOT NULL"
        );
        log.info("Updated MySQL job_status_history.event_type enum to allow PAYMENT_RECORDED.");
    }

    private void syncRoleCheckConstraint() {
        List<String> clauses = jdbcTemplate.queryForList(
                """
                        SELECT CHECK_CLAUSE
                        FROM information_schema.CHECK_CONSTRAINTS
                        WHERE CONSTRAINT_SCHEMA = DATABASE()
                          AND CONSTRAINT_NAME = 'chk_users_role'
                        """,
                String.class
        );
        if (clauses.isEmpty()) {
            return;
        }
        String clause = clauses.getFirst();
        if (clause != null && clause.contains("CUSTOMER")) {
            return;
        }
        jdbcTemplate.execute("ALTER TABLE users DROP CHECK chk_users_role");
        jdbcTemplate.execute(
                "ALTER TABLE users ADD CONSTRAINT chk_users_role CHECK (role IN ('ADMIN', 'TECHNICIAN', 'CUSTOMER'))"
        );
        log.info("Updated MySQL check constraint chk_users_role to allow CUSTOMER accounts.");
    }

    private void syncRoleColumnEnum() {
        List<String> columnTypes = jdbcTemplate.queryForList(
                """
                        SELECT COLUMN_TYPE
                        FROM information_schema.COLUMNS
                        WHERE TABLE_SCHEMA = DATABASE()
                          AND TABLE_NAME = 'users'
                          AND COLUMN_NAME = 'role'
                        """,
                String.class
        );
        if (columnTypes.isEmpty()) {
            return;
        }
        String columnType = columnTypes.getFirst();
        if (columnType == null
                || !columnType.toLowerCase(Locale.ROOT).startsWith("enum(")
                || columnType.contains("CUSTOMER")) {
            return;
        }
        jdbcTemplate.execute(
                "ALTER TABLE users MODIFY COLUMN role ENUM('ADMIN', 'TECHNICIAN', 'CUSTOMER') NOT NULL"
        );
        log.info("Updated MySQL users.role column enum to allow CUSTOMER accounts.");
    }

    private void publishAllExistingReviews() {
        Integer tableCount = jdbcTemplate.queryForObject(
                """
                        SELECT COUNT(*)
                        FROM information_schema.TABLES
                        WHERE TABLE_SCHEMA = DATABASE()
                          AND TABLE_NAME = 'repair_reviews'
                        """,
                Integer.class
        );
        if (tableCount == null || tableCount == 0) {
            return;
        }
        int updated = jdbcTemplate.update(
                """
                        UPDATE repair_reviews
                        SET hidden = false,
                            share_comment = (TRIM(review_text) <> '')
                        WHERE hidden = true
                           OR share_comment <> (TRIM(review_text) <> '')
                        """
        );
        if (updated > 0) {
            log.info("Published {} existing customer review(s) publicly.", updated);
        }
    }

    private void backfillMissingQuoteOtps() {
        Integer tableCount = jdbcTemplate.queryForObject(
                """
                        SELECT COUNT(*)
                        FROM information_schema.TABLES
                        WHERE TABLE_SCHEMA = DATABASE()
                          AND TABLE_NAME = 'job_cards'
                        """,
                Integer.class
        );
        if (tableCount == null || tableCount == 0) {
            return;
        }
        List<Long> missingOtpIds = jdbcTemplate.queryForList(
                """
                        SELECT id FROM job_cards
                        WHERE status IN ('ON_SITE', 'IN_REPAIR')
                          AND (quote_otp_hash IS NULL OR quote_otp_encrypted IS NULL)
                        """,
                Long.class
        );
        for (Long jobId : missingOtpIds) {
            String rawOtp = TrackingCodeUtils.generateQuoteApprovalOtp();
            jdbcTemplate.update(
                    "UPDATE job_cards SET quote_otp_hash = ?, quote_otp_encrypted = ? WHERE id = ?",
                    TrackingCodeUtils.sha256Hex(rawOtp),
                    trackingCodeCipher.encrypt(rawOtp),
                    jobId
            );
        }
        if (!missingOtpIds.isEmpty()) {
            log.info("Backfilled customer approval OTP for {} active ON_SITE/IN_REPAIR job(s).", missingOtpIds.size());
        }
    }
}
