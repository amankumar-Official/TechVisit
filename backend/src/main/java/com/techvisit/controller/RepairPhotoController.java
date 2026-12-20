package com.techvisit.controller;

import com.techvisit.dto.publicapi.BookingCreatedResponse;
import com.techvisit.dto.publicapi.CreatePublicBookingRequest;
import com.techvisit.security.SecurityUtils;
import com.techvisit.service.PublicBookingService;
import com.techvisit.service.RepairPhotoService;
import jakarta.validation.Valid;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.core.io.Resource;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartHttpServletRequest;

@RestController
@RequiredArgsConstructor
public class RepairPhotoController {
    private final RepairPhotoService photos;
    private final PublicBookingService bookings;

    @PostMapping(value = {"/api/public/requests", "/api/customer/bookings"}, consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<BookingCreatedResponse> create(
            @Valid @RequestPart("booking") CreatePublicBookingRequest booking, MultipartHttpServletRequest form) {
        var user = SecurityUtils.requireCurrentUser();
        var result = photos.withPhotos(booking.reportedIssues().size(), form.getMultiFileMap(),
                ids -> bookings.createPublicBooking(booking, user, ids));
        return ResponseEntity.status(HttpStatus.CREATED).cacheControl(CacheControl.noStore()).body(result);
    }

    @GetMapping(value = "/api/repair-photos/{jobNumber}/{id}", produces = MediaType.IMAGE_JPEG_VALUE)
    public ResponseEntity<Resource> photo(@PathVariable String jobNumber, @PathVariable UUID id,
                                           @RequestParam(defaultValue = "false") boolean thumbnail) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).contentType(MediaType.IMAGE_JPEG)
                .body(photos.read(jobNumber, id, thumbnail, SecurityUtils.requireCurrentUser()));
    }
}
