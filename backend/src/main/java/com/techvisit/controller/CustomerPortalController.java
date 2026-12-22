package com.techvisit.controller;

import com.techvisit.dto.customer.CustomerPaymentRequest;
import com.techvisit.dto.customer.CustomerProfileResponse;
import com.techvisit.dto.customer.CustomerRescheduleRequest;
import com.techvisit.dto.publicapi.BookingCreatedResponse;
import com.techvisit.dto.publicapi.CancelBookingRequest;
import com.techvisit.dto.publicapi.CreatePublicBookingRequest;
import com.techvisit.dto.publicapi.PublicTrackResponse;
import com.techvisit.security.SecurityUtils;
import com.techvisit.service.CustomerPortalService;
import com.techvisit.service.PublicBookingService;
import jakarta.validation.Valid;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/customer")
@RequiredArgsConstructor
public class CustomerPortalController {

    private final CustomerPortalService customerPortalService;
    private final PublicBookingService publicBookingService;

    @GetMapping("/profile")
    public ResponseEntity<CustomerProfileResponse> getProfile() {
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(customerPortalService.getProfile(SecurityUtils.requireCurrentUser()));
    }

    @GetMapping("/bookings")
    public ResponseEntity<List<PublicTrackResponse>> listMyBookings() {
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(customerPortalService.listMyBookings(SecurityUtils.requireCurrentUser()));
    }

    @PostMapping(value = "/bookings", consumes = "application/json")
    public ResponseEntity<BookingCreatedResponse> createBooking(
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

    @GetMapping("/bookings/{jobNumber}")
    public ResponseEntity<PublicTrackResponse> getMyBooking(@PathVariable String jobNumber) {
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(customerPortalService.getMyBooking(jobNumber, SecurityUtils.requireCurrentUser()));
    }

    @PostMapping("/bookings/{jobNumber}/cancel")
    public ResponseEntity<PublicTrackResponse> cancelMyBooking(
            @PathVariable String jobNumber,
            @Valid @RequestBody CancelBookingRequest request
    ) {
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(customerPortalService.cancelMyBooking(jobNumber, request, SecurityUtils.requireCurrentUser()));
    }

    @PatchMapping("/bookings/{jobNumber}/reschedule")
    public ResponseEntity<PublicTrackResponse> rescheduleMyBooking(
            @PathVariable String jobNumber,
            @Valid @RequestBody CustomerRescheduleRequest request
    ) {
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(customerPortalService.rescheduleMyBooking(jobNumber, request, SecurityUtils.requireCurrentUser()));
    }

    @PostMapping("/bookings/{jobNumber}/pay")
    public ResponseEntity<PublicTrackResponse> recordCustomerPayment(
            @PathVariable String jobNumber,
            @Valid @RequestBody CustomerPaymentRequest request
    ) {
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(customerPortalService.recordCustomerPayment(jobNumber, request, SecurityUtils.requireCurrentUser()));
    }
}
