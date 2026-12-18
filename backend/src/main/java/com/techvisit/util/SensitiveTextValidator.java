package com.techvisit.util;

import com.techvisit.exception.BadRequestException;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Rejects obvious email addresses and phone numbers inside publicly visible
 * or technician-queue-visible text fields.
 */
public final class SensitiveTextValidator {

    private static final Pattern EMAIL_PATTERN =
            Pattern.compile("(?i)[a-z0-9._%+-]+@[a-z0-9.-]+\\.[a-z]{2,}");

    private static final Pattern DIGIT_SEQUENCE_PATTERN =
            Pattern.compile("(?<!\\d)(?:\\+?\\d[\\d\\s().-]{8,}\\d)(?!\\d)");

    private SensitiveTextValidator() {
    }

    public static void assertNoContactLeak(String value, String fieldName) {
        if (value == null || value.isBlank()) {
            return;
        }
        if (EMAIL_PATTERN.matcher(value).find()) {
            throw new BadRequestException(
                    "Shared text must not include an email address.",
                    Map.of(fieldName, "Remove email addresses from shared text; use private details or customer contact fields instead.")
            );
        }
        Matcher phoneMatcher = DIGIT_SEQUENCE_PATTERN.matcher(value);
        while (phoneMatcher.find()) {
            String candidate = phoneMatcher.group();
            String digitsOnly = candidate.replaceAll("\\D", "");
            if (digitsOnly.length() >= 10) {
                throw new BadRequestException(
                        "Shared text must not include a phone number.",
                        Map.of(fieldName, "Remove phone numbers from shared text; use customer contact fields or private details instead.")
                );
            }
        }
    }
}
