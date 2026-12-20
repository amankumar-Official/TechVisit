package com.techvisit.config;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.boot.EnvironmentPostProcessor;
import org.springframework.boot.SpringApplication;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.MapPropertySource;

/**
 * Loads optional local {@code .env} files into the Spring environment at lowest precedence
 * so IDE launchers and {@code mvn spring-boot:run} work automatically when {@code .env} exists
 * on disk, while explicit environment variables and CLI arguments always win.
 */
public class DotEnvEnvironmentPostProcessor implements EnvironmentPostProcessor {

    private static final String PROPERTY_SOURCE_NAME = "techvisitDotEnv";
    private static final List<Path> CANDIDATE_FILES = List.of(
            Path.of(".env"),
            Path.of("backend", ".env"),
            Path.of("..", ".env")
    );

    @Override
    public void postProcessEnvironment(ConfigurableEnvironment environment, SpringApplication application) {
        if (environment.getPropertySources().contains(PROPERTY_SOURCE_NAME)) {
            return;
        }
        for (Path candidate : CANDIDATE_FILES) {
            if (Files.isRegularFile(candidate)) {
                Map<String, Object> parsed = parseDotEnv(candidate);
                if (!parsed.isEmpty()) {
                    environment.getPropertySources().addLast(new MapPropertySource(PROPERTY_SOURCE_NAME, parsed));
                }
                return;
            }
        }
    }

    public static Map<String, Object> parseDotEnv(Path file) {
        Map<String, Object> values = new LinkedHashMap<>();
        try {
            for (String rawLine : Files.readAllLines(file, StandardCharsets.UTF_8)) {
                String line = rawLine.trim();
                if (line.isEmpty() || line.startsWith("#")) {
                    continue;
                }
                if (line.startsWith("export ")) {
                    line = line.substring(7).trim();
                }
                int eqIndex = line.indexOf('=');
                if (eqIndex <= 0) {
                    continue;
                }
                String key = line.substring(0, eqIndex).trim();
                String value = line.substring(eqIndex + 1).trim();
                if ((value.startsWith("\"") && value.endsWith("\"") && value.length() >= 2)
                        || (value.startsWith("'") && value.endsWith("'") && value.length() >= 2)) {
                    value = value.substring(1, value.length() - 1);
                }
                if (!key.isEmpty()) {
                    values.put(key, value);
                }
            }
        } catch (IOException ignored) {
            // Leave environment unchanged if optional .env cannot be read
        }
        return values;
    }
}
