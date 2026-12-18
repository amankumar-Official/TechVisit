package com.techvisit.dto.admin;

import com.techvisit.dto.publicapi.CreateBookingIssueRequest;
import com.techvisit.enums.DeviceType;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

public record AdminCreateJobCardRequest(
        @NotBlank(message = "Contact name is required.")
        @Size(max = 120, message = "Name must be 120 characters or fewer.")
        String name,

        @NotBlank(message = "Phone number is required.")
        @Size(max = 20, message = "Phone must be 20 characters or fewer.")
        String phone,

        @Email(message = "Enter a valid email address.")
        @Size(max = 180, message = "Email must be 180 characters or fewer.")
        String email,

        @NotNull(message = "Device type is required.")
        DeviceType deviceType,

        @NotBlank(message = "Device brand and model are required.")
        @Size(max = 150, message = "Device brand/model must be 150 characters or fewer.")
        String deviceBrandModel,

        @Size(max = 80, message = "Serial or IMEI must be 80 characters or fewer.")
        String serialOrImei,

        @NotEmpty(message = "At least one reported issue is required.")
        @Size(max = 20, message = "At most 20 issues can be submitted in one request.")
        List<@Valid CreateBookingIssueRequest> reportedIssues,

        @NotBlank(message = "Area / neighborhood is required.")
        @Size(max = 100, message = "Area must be 100 characters or fewer.")
        String area,

        @NotBlank(message = "City is required.")
        @Size(max = 100, message = "City must be 100 characters or fewer.")
        String city,

        @NotBlank(message = "Postal code is required.")
        @Size(max = 20, message = "Postal code must be 20 characters or fewer.")
        String postalCode,

        @NotBlank(message = "Address line is required.")
        @Size(max = 255, message = "Address line must be 255 characters or fewer.")
        String addressLine,

        @Size(max = 500, message = "Visit instructions must be 500 characters or fewer.")
        String visitInstructions,

        @NotNull(message = "Visit start time is required.")
        Instant visitStart,

        @DecimalMin(value = "0.00", message = "Advance paid cannot be negative.")
        BigDecimal advancePaid,

        @DecimalMin(value = "0.00", message = "Tax percent cannot be negative.")
        @DecimalMax(value = "100.00", message = "Tax percent cannot exceed 100.")
        BigDecimal taxPercent
) {
}
