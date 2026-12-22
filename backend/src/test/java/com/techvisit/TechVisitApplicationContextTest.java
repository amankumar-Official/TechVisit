package com.techvisit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.techvisit.config.DotEnvEnvironmentPostProcessor;
import com.techvisit.config.TechVisitProperties;
import com.techvisit.repository.UserRepository;
import com.techvisit.support.AbstractMySqlIntegrationTest;
import jakarta.persistence.EntityManagerFactory;
import jakarta.persistence.metamodel.EntityType;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.Base64;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.env.PropertiesPropertySourceLoader;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.env.PropertySource;
import org.springframework.core.io.ClassPathResource;

@SpringBootTest
class TechVisitApplicationContextTest extends AbstractMySqlIntegrationTest {

    @Autowired
    private Clock clock;

    @Autowired
    private TechVisitProperties properties;

    @Autowired
    private EntityManagerFactory entityManagerFactory;

    @Autowired
    private UserRepository existingUserRepository;

    @Autowired
    private org.springframework.core.env.Environment environment;

    @Test
    void contextLoadsWithHibernateSchemaAndConfiguredTimeSettings() {
        assertThat(clock.getZone()).isEqualTo(ZoneOffset.UTC);
        assertThat(properties.getShop().getTimeZone()).isEqualTo(ZoneId.of("Asia/Kolkata"));
        assertThat(properties.getPricing().getDefaultTaxPercent()).isEqualByComparingTo(new BigDecimal("18.00"));
        assertThat(entityManagerFactory.getMetamodel().getEntities())
                .extracting(EntityType::getName)
                .containsExactlyInAnyOrder(
                        "User",
                        "Customer",
                        "JobCard",
                        "JobStatusHistory",
                        "SparePart",
                        "JobCardPart",
                        "RepairReview",
                        "RefreshTokenSession"
                );
    }

    @Test
    void applicationPropertiesRequiresEnvSecretsAndLeavesAdminBootstrapDisabled() throws Exception {
        List<PropertySource<?>> mainDocs = new PropertiesPropertySourceLoader()
                .load("application.properties", new ClassPathResource("application.properties"));
        assertThat(mainDocs).hasSize(1);
        PropertySource<?> main = mainDocs.get(0);
        assertThat(main.getProperty("spring.datasource.url")).isNotNull();
        assertThat(main.getProperty("spring.datasource.username")).isEqualTo("${DB_USERNAME:}");
        assertThat(main.getProperty("spring.datasource.password")).isEqualTo("${DB_PASSWORD:}");
        assertThat(main.getProperty("techvisit.jwt.secret")).isEqualTo("${TECHVISIT_JWT_SECRET:}");
        assertThat(main.getProperty("techvisit.bootstrap.admin.email"))
                .isEqualTo("${TECHVISIT_BOOTSTRAP_ADMIN_EMAIL:}");
        assertThat(main.getProperty("techvisit.bootstrap.admin.password"))
                .isEqualTo("${TECHVISIT_BOOTSTRAP_ADMIN_PASSWORD:}");

        List<PropertySource<?>> testDocs = new PropertiesPropertySourceLoader()
                .load("application-test.properties", new ClassPathResource("application-test.properties"));
        assertThat(testDocs).hasSize(1);
        PropertySource<?> testProps = testDocs.get(0);
        assertThat(testProps.getProperty("spring.datasource.username")).isEqualTo("${DB_USERNAME:}");
        assertThat(testProps.getProperty("spring.datasource.password")).isEqualTo("${DB_PASSWORD:}");
        assertThat(testProps.getProperty("techvisit.jwt.secret")).isNull();

        String rawPropertiesText = new String(
                new ClassPathResource("application.properties").getInputStream().readAllBytes(),
                StandardCharsets.UTF_8
        );
        assertThat(rawPropertiesText).doesNotContain("admin@myshop.com", "Am@n$Abhi", "VGVjaFZpc2l0");
    }

    @Test
    void startupFailsWithoutRequiredJwtSecretAndSkipsDisabledAdminBootstrap() {
        byte[] keyBytes = new byte[64];
        new SecureRandom().nextBytes(keyBytes);
        String runtimeKey = Base64.getEncoder().encodeToString(keyBytes);

        long existingCountBefore = existingUserRepository.count();

        // Missing or blank signing key must prevent application startup
        assertThatThrownBy(() -> new SpringApplicationBuilder(TechVisitApplication.class)
                .web(WebApplicationType.NONE)
                .run(
                        "--spring.profiles.active=test",
                        "--techvisit.jwt.secret=",
                        "--spring.jpa.hibernate.ddl-auto=none"
                ))
                .isInstanceOf(Exception.class);

        // Missing DB credentials must also fail startup cleanly
        assertThatThrownBy(() -> new SpringApplicationBuilder(TechVisitApplication.class)
                .web(WebApplicationType.NONE)
                .run(
                        "--spring.profiles.active=test",
                        "--spring.datasource.username=",
                        "--spring.datasource.password=",
                        "--techvisit.jwt.secret=" + runtimeKey,
                        "--spring.jpa.hibernate.ddl-auto=none"
                ))
                .isInstanceOf(Exception.class);

        // Valid runtime credentials + unset bootstrap credentials start cleanly without creating any admin row
        String dbUser = environment.getProperty("spring.datasource.username", "");
        String dbPass = environment.getProperty("spring.datasource.password", "");
        try (var ctx = new SpringApplicationBuilder(TechVisitApplication.class)
                .web(WebApplicationType.NONE)
                .run(
                        "--spring.profiles.active=test",
                        "--spring.datasource.username=" + dbUser,
                        "--spring.datasource.password=" + dbPass,
                        "--techvisit.jwt.secret=" + runtimeKey,
                        "--techvisit.bootstrap.admin.email=",
                        "--techvisit.bootstrap.admin.password="
                )) {
            UserRepository users = ctx.getBean(UserRepository.class);
            assertThat(users.count()).isEqualTo(existingCountBefore);
            assertThat(users.existsByEmailIgnoreCase("admin@myshop.com")).isFalse();
        }
    }

    @Test
    void dotEnvParserHandlesCommentsQuotedSpacesAndBase64Padding(@TempDir Path tempDir) throws Exception {
        Path envFile = tempDir.resolve(".env");
        Files.writeString(envFile, """
                # comment line
                DB_USERNAME=root
                DB_PASSWORD="pass with space"
                export TECHVISIT_JWT_SECRET='dGVzdC1rZXktd2l0aC1wYWRkaW5n=='
                """, StandardCharsets.UTF_8);

        var parsed = DotEnvEnvironmentPostProcessor.parseDotEnv(envFile);
        assertThat(parsed)
                .containsEntry("DB_USERNAME", "root")
                .containsEntry("DB_PASSWORD", "pass with space")
                .containsEntry("TECHVISIT_JWT_SECRET", "dGVzdC1rZXktd2l0aC1wYWRkaW5n==");
    }
}
