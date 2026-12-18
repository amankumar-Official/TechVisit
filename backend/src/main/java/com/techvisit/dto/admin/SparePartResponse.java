package com.techvisit.dto.admin;

import java.math.BigDecimal;

public record SparePartResponse(
        Long id,
        String partName,
        String sku,
        BigDecimal unitPrice,
        int stockQuantity,
        int lowStockThreshold,
        Long version
) {
}
