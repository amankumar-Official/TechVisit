package com.techvisit.dto.admin;

import jakarta.validation.constraints.NotNull;

public record UpdateTechnicianActiveRequest(
        @NotNull(message = "Active status is required.")
        Boolean active
) {
}
