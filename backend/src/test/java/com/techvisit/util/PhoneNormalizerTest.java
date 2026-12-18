package com.techvisit.util;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.techvisit.exception.BadRequestException;
import org.junit.jupiter.api.Test;

class PhoneNormalizerTest {

    @Test
    void normalizesSupportedIndianPhoneFormats() {
        assertThat(PhoneNormalizer.normalize("9876543210")).isEqualTo("+919876543210");
        assertThat(PhoneNormalizer.normalize("09876543210")).isEqualTo("+919876543210");
        assertThat(PhoneNormalizer.normalize("919876543210")).isEqualTo("+919876543210");
        assertThat(PhoneNormalizer.normalize("+91 98765-43210")).isEqualTo("+919876543210");
        assertThat(PhoneNormalizer.normalize("+91 (987) 654-3210")).isEqualTo("+919876543210");
    }

    @Test
    void rejectsInvalidPhoneNumbers() {
        assertThatThrownBy(() -> PhoneNormalizer.normalize("5876543210"))
                .isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> PhoneNormalizer.normalize("987654321"))
                .isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> PhoneNormalizer.normalize("+19876543210"))
                .isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> PhoneNormalizer.normalize("   "))
                .isInstanceOf(BadRequestException.class);
    }
}
