package com.techvisit.dto.customer;

import com.techvisit.enums.PaymentMethod;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public record CustomerPaymentRequest(
        @NotNull(message = "Select a payment method.")
        PaymentMethod paymentMethod,

        @Size(max = 80, message = "Payment reference must be 80 characters or fewer.")
        String paymentReference
) {
}
