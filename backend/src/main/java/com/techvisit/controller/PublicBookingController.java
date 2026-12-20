package com.techvisit.controller;

import com.techvisit.dto.publicapi.BookingCreatedResponse;
import com.techvisit.dto.publicapi.CancelBookingRequest;
import com.techvisit.dto.publicapi.CreatePublicBookingRequest;
import com.techvisit.dto.publicapi.PublicTrackResponse;
import com.techvisit.dto.publicapi.SlotOptionDto;
import com.techvisit.security.SecurityUtils;
import com.techvisit.service.PublicBookingService;
import jakarta.validation.Valid;
import java.time.LocalDate;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/public")
@RequiredArgsConstructor
public class PublicBookingController {

    private final PublicBookingService publicBookingService;

    @GetMapping("/slots")
    public ResponseEntity<List<SlotOptionDto>> getAvailableSlots(
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date
    ) {
        return ResponseEntity.ok(publicBookingService.getAvailableSlots(date));
    }

    @PostMapping(value = "/requests", consumes = "application/json")
    public ResponseEntity<BookingCreatedResponse> createPublicBooking(
            @Valid @RequestBody CreatePublicBookingRequest request
    ) {
        BookingCreatedResponse created = publicBookingService.createPublicBooking(
                request,
                SecurityUtils.requireCurrentUser()
        );
        return ResponseEntity.status(HttpStatus.CREATED)
                .cacheControl(CacheControl.noStore())
                .body(created);
    }

    @GetMapping("/track/{jobNumber}")
    public ResponseEntity<PublicTrackResponse> trackBooking(
            @PathVariable String jobNumber,
            @RequestHeader(value = "X-Tracking-Code", required = false) String trackingCode
    ) {
        PublicTrackResponse response = publicBookingService.trackBooking(jobNumber, trackingCode);
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(response);
    }

    @PostMapping("/track/{jobNumber}/cancel")
    public ResponseEntity<PublicTrackResponse> cancelBooking(
            @PathVariable String jobNumber,
            @RequestHeader(value = "X-Tracking-Code", required = false) String trackingCode,
            @Valid @RequestBody CancelBookingRequest request
    ) {
        PublicTrackResponse response = publicBookingService.cancelBooking(jobNumber, trackingCode, request);
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(response);
    }
}
