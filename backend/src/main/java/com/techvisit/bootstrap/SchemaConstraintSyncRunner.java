package com.techvisit.bootstrap;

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

    @Override
    public void run(ApplicationArguments args) {
        syncRoleCheckConstraint();
        syncRoleColumnEnum();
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
}
