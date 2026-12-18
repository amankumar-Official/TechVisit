package com.techvisit.service;

import com.techvisit.config.TechVisitProperties;
import com.techvisit.exception.ConflictException;
import com.techvisit.repository.JobCardRepository;
import java.time.Clock;
import java.time.Instant;
import java.time.ZonedDateTime;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * Derives sequential {@code TV-YYYY-NNNN} job numbers using the shop year from {@link Clock}.
 */
@Component
@RequiredArgsConstructor
public class JobNumberGenerator {

    private final JobCardRepository jobCardRepository;
    private final TechVisitProperties properties;
    private final Clock clock;

    public String nextJobNumber() {
        int year = ZonedDateTime.ofInstant(Instant.now(clock), properties.getShop().getTimeZone()).getYear();
        String prefix = "TV-" + year + "-";
        int expectedLength = prefix.length() + 4;
        int nextSeq = jobCardRepository.findMaxValidJobNumberByPrefix(prefix + "%", expectedLength)
                .map(max -> parseSequence(max, prefix) + 1)
                .orElse(1);

        if (nextSeq > 9999) {
            throw new ConflictException("Job sequence limit (9999) has been exhausted for year " + year + ".");
        }
        return String.format("%s%04d", prefix, nextSeq);
    }

    private int parseSequence(String jobNumber, String expectedPrefix) {
        if (jobNumber == null || !jobNumber.startsWith(expectedPrefix)) {
            return 0;
        }
        try {
            return Integer.parseInt(jobNumber.substring(expectedPrefix.length()));
        } catch (NumberFormatException ex) {
            return 0;
        }
    }
}
