package com.techvisit.controller;

import com.techvisit.dto.admin.AdminBookingCreatedResponse;
import com.techvisit.dto.admin.AdminCancelJobCardRequest;
import com.techvisit.dto.admin.AdminCreateJobCardRequest;
import com.techvisit.dto.admin.AdminRescheduleRequest;
import com.techvisit.dto.admin.TrackingCodeRotatedResponse;
import com.techvisit.dto.common.PageResponse;
import com.techvisit.dto.job.AcceptJobCardRequest;
import com.techvisit.dto.job.AddJobPartRequest;
import com.techvisit.dto.job.AvailableJobCardDto;
import com.techvisit.dto.job.CloseJobCardRequest;
import com.techvisit.dto.job.JobDetailResponse;
import com.techvisit.dto.job.JobSummaryDto;
import com.techvisit.dto.job.RecordQuoteRequest;
import com.techvisit.dto.job.ReleaseJobCardRequest;
import com.techvisit.dto.job.ReleaseJobCardResponse;
import com.techvisit.dto.job.ScheduleRevisitRequest;
import com.techvisit.dto.job.UpdateIssueOutcomeRequest;
import com.techvisit.dto.job.UpdateJobStatusRequest;
import com.techvisit.enums.DeviceType;
import com.techvisit.enums.JobStatus;
import com.techvisit.security.SecurityUtils;
import com.techvisit.service.InvoicePdfService;
import com.techvisit.service.JobCardService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/job-cards")
@RequiredArgsConstructor
public class JobCardController {

    private final JobCardService jobCardService;
    private final InvoicePdfService invoicePdfService;

    @GetMapping("/available")
    public ResponseEntity<PageResponse<AvailableJobCardDto>> getAvailable(
            @RequestParam(required = false) String area,
            @RequestParam(required = false) DeviceType deviceType,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size
    ) {
        return ResponseEntity.ok(jobCardService.getAvailableJobs(area, deviceType, page, size));
    }

    @PostMapping("/{id}/accept")
    public ResponseEntity<JobDetailResponse> accept(
            @PathVariable Long id,
            @Valid @RequestBody AcceptJobCardRequest request
    ) {
        return ResponseEntity.ok(jobCardService.acceptJobCard(id, request, SecurityUtils.requireCurrentUser()));
    }

    @GetMapping
    public ResponseEntity<PageResponse<JobSummaryDto>> list(
            @RequestParam(required = false) JobStatus status,
            @RequestParam(required = false) String search,
            @RequestParam(required = false) Boolean expired,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size
    ) {
        return ResponseEntity.ok(
                jobCardService.listJobCards(status, search, expired, page, size, SecurityUtils.requireCurrentUser())
        );
    }

    @GetMapping("/{id}")
    public ResponseEntity<JobDetailResponse> getById(@PathVariable Long id) {
        return ResponseEntity.ok(jobCardService.getJobCardDetail(id, SecurityUtils.requireCurrentUser()));
    }

    @PostMapping("/{id}/release")
    public ResponseEntity<ReleaseJobCardResponse> release(
            @PathVariable Long id,
            @Valid @RequestBody ReleaseJobCardRequest request
    ) {
        return ResponseEntity.ok(jobCardService.releaseJobCard(id, request, SecurityUtils.requireCurrentUser()));
    }

    @PatchMapping("/{id}/status")
    public ResponseEntity<JobDetailResponse> updateStatus(
            @PathVariable Long id,
            @Valid @RequestBody UpdateJobStatusRequest request
    ) {
        return ResponseEntity.ok(jobCardService.updateJobStatus(id, request, SecurityUtils.requireCurrentUser()));
    }

    @PostMapping("/{id}/quote")
    public ResponseEntity<JobDetailResponse> recordQuote(
            @PathVariable Long id,
            @Valid @RequestBody RecordQuoteRequest request
    ) {
        return ResponseEntity.ok(jobCardService.recordQuote(id, request, SecurityUtils.requireCurrentUser()));
    }

    @PatchMapping("/{id}/issues/{issueId}")
    public ResponseEntity<JobDetailResponse> updateIssueOutcome(
            @PathVariable Long id,
            @PathVariable String issueId,
            @Valid @RequestBody UpdateIssueOutcomeRequest request
    ) {
        return ResponseEntity.ok(
                jobCardService.updateIssueOutcome(id, issueId, request, SecurityUtils.requireCurrentUser())
        );
    }

    @PostMapping("/{id}/parts")
    public ResponseEntity<JobDetailResponse> addPart(
            @PathVariable Long id,
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
            @Valid @RequestBody AddJobPartRequest request
    ) {
        return ResponseEntity.ok(
                jobCardService.addPart(id, idempotencyKey, request, SecurityUtils.requireCurrentUser())
        );
    }

    @PostMapping("/{id}/revisit")
    public ResponseEntity<JobDetailResponse> scheduleRevisit(
            @PathVariable Long id,
            @Valid @RequestBody ScheduleRevisitRequest request
    ) {
        return ResponseEntity.ok(jobCardService.scheduleRevisit(id, request, SecurityUtils.requireCurrentUser()));
    }

    @PostMapping("/{id}/close")
    public ResponseEntity<JobDetailResponse> close(
            @PathVariable Long id,
            @Valid @RequestBody CloseJobCardRequest request
    ) {
        return ResponseEntity.ok(jobCardService.closeJobCard(id, request, SecurityUtils.requireCurrentUser()));
    }

    @PostMapping
    public ResponseEntity<AdminBookingCreatedResponse> createByAdmin(
            @Valid @RequestBody AdminCreateJobCardRequest request
    ) {
        AdminBookingCreatedResponse created =
                jobCardService.createJobCardByAdmin(request, SecurityUtils.requireCurrentUser());
        return ResponseEntity.status(HttpStatus.CREATED)
                .cacheControl(CacheControl.noStore())
                .body(created);
    }

    @PostMapping("/{id}/cancel")
    public ResponseEntity<JobDetailResponse> cancelByAdmin(
            @PathVariable Long id,
            @Valid @RequestBody AdminCancelJobCardRequest request
    ) {
        return ResponseEntity.ok(jobCardService.cancelJobCardByAdmin(id, request, SecurityUtils.requireCurrentUser()));
    }

    @PatchMapping("/{id}/schedule")
    public ResponseEntity<JobDetailResponse> rescheduleByAdmin(
            @PathVariable Long id,
            @Valid @RequestBody AdminRescheduleRequest request
    ) {
        return ResponseEntity.ok(
                jobCardService.rescheduleJobCardByAdmin(id, request, SecurityUtils.requireCurrentUser())
        );
    }

    @PostMapping("/{id}/tracking-code")
    public ResponseEntity<TrackingCodeRotatedResponse> rotateTrackingCode(@PathVariable Long id) {
        TrackingCodeRotatedResponse rotated =
                jobCardService.rotateTrackingCode(id, SecurityUtils.requireCurrentUser());
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(rotated);
    }

    @GetMapping("/{id}/invoice")
    public ResponseEntity<byte[]> downloadInvoice(@PathVariable Long id) {
        InvoicePdfService.GeneratedInvoice invoice = invoicePdfService.generateInvoice(id);
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_PDF);
        headers.setContentDisposition(
                ContentDisposition.attachment()
                        .filename("invoice-" + invoice.jobNumber() + ".pdf")
                        .build()
        );
        headers.setCacheControl(CacheControl.noStore());
        return new ResponseEntity<>(invoice.pdfBytes(), headers, HttpStatus.OK);
    }
}
