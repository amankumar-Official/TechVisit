package com.techvisit.util;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.techvisit.exception.BadRequestException;
import org.junit.jupiter.api.Test;

class SensitiveTextValidatorTest {

    @Test
    void allowsNormalTechnicalDescriptionsAndModelNumbers() {
        assertThatCode(() -> SensitiveTextValidator.assertNoContactLeak(
                "Dell XPS 13 9310 battery drains in 15 mins on 1920x1080 display", "symptom"))
                .doesNotThrowAnyException();
        assertThatCode(() -> SensitiveTextValidator.assertNoContactLeak(
                "USB-C 3.2 port loose after 2025 charger replacement", "symptom"))
                .doesNotThrowAnyException();
    }

    @Test
    void rejectsPhoneAndEmailLeaksInSharedText() {
        assertThatThrownBy(() -> SensitiveTextValidator.assertNoContactLeak(
                "Call me on 9876543210 at the gate", "symptom"))
                .isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> SensitiveTextValidator.assertNoContactLeak(
                "WhatsApp +91 98765-43210 when reaching", "symptom"))
                .isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> SensitiveTextValidator.assertNoContactLeak(
                "Email invoice to ananya@example.com", "symptom"))
                .isInstanceOf(BadRequestException.class);
    }
}
