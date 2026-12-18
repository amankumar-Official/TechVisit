package com.techvisit.dto.admin;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;

public record UpdateSparePartRequest(
        @NotBlank(message = "Part name is required.")
        @Size(max = 150, message = "Part name must be 150 characters or fewer.")
        String partName,

        @NotBlank(message = "SKU is required.")
        @Size(max = 64, message = "SKU must be 64 characters or fewer.")
        String sku,

        @NotNull(message = "Unit price is required.")
        @DecimalMin(value = "0.00", message = "Unit price cannot be negative.")
        BigDecimal unitPrice,

        @NotNull(message = "Stock quantity is required.")
        @Min(value = 0, message = "Stock quantity cannot be negative.")
        Integer stockQuantity,

        @NotNull(message = "Low stock threshold is required.")
        @Min(value = 0, message = "Low stock threshold cannot be negative.")
        Integer lowStockThreshold,

        @NotNull(message = "Version is required for optimistic locking.")
        Long version
) {
}
