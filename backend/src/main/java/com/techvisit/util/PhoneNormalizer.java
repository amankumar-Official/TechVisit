package com.techvisit.util;

import com.techvisit.exception.BadRequestException;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * Normalizes Indian phone numbers to canonical {@code +91XXXXXXXXXX} format.
 */
public final class PhoneNormalizer {

    private static final Pattern STRIP_FORMATTING = Pattern.compile("[\\s\\-()]+");
    private static final Pattern TEN_DIGIT = Pattern.compile("^[6-9]\\d{9}$");
    private static final Pattern ZERO_PREFIX = Pattern.compile("^0([6-9]\\d{9})$");
    private static final Pattern COUNTRY_NO_PLUS = Pattern.compile("^91([6-9]\\d{9})$");
    private static final Pattern COUNTRY_PLUS = Pattern.compile("^\\+91([6-9]\\d{9})$");

    private PhoneNormalizer() {
    }

    public static String normalize(String rawPhone) {
        if (rawPhone == null || rawPhone.isBlank()) {
            throw new BadRequestException(
                    "Phone number is required.",
                    Map.of("phone", "Phone number must be a valid 10-digit Indian mobile number.")
            );
        }
        String compact = STRIP_FORMATTING.matcher(rawPhone.trim()).replaceAll("");

        if (TEN_DIGIT.matcher(compact).matches()) {
            return "+91" + compact;
        }
        var zeroMatch = ZERO_PREFIX.matcher(compact);
        if (zeroMatch.matches()) {
            return "+91" + zeroMatch.group(1);
        }
        var countryMatch = COUNTRY_NO_PLUS.matcher(compact);
        if (countryMatch.matches()) {
            return "+91" + countryMatch.group(1);
        }
        var plusMatch = COUNTRY_PLUS.matcher(compact);
        if (plusMatch.matches()) {
            return "+91" + plusMatch.group(1);
        }

        throw new BadRequestException(
                "Invalid Indian mobile number format.",
                Map.of("phone", "Enter a valid 10-digit Indian mobile number starting with 6-9 (optional 0, 91, or +91 prefix).")
        );
    }
}
