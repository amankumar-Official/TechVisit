package com.techvisit.service;

import com.techvisit.dto.customer.CustomerProfileResponse;
import com.techvisit.dto.publicapi.CancelBookingRequest;
import com.techvisit.dto.publicapi.PublicTrackResponse;
import com.techvisit.entity.Customer;
import com.techvisit.entity.JobCard;
import com.techvisit.entity.JobCardPart;
import com.techvisit.entity.JobStatusHistory;
import com.techvisit.entity.User;
import com.techvisit.exception.ResourceNotFoundException;
import com.techvisit.repository.CustomerRepository;
import com.techvisit.repository.JobCardPartRepository;
import com.techvisit.repository.JobCardRepository;
import com.techvisit.repository.JobStatusHistoryRepository;
import com.techvisit.repository.UserRepository;
import com.techvisit.security.TechVisitUserPrincipal;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Provides authenticated customer self-service operations scoped strictly to the signed-in customer account.
 */
@Service
@RequiredArgsConstructor
public class CustomerPortalService {

    private static final String BOOKING_NOT_FOUND = "Repair request was not found.";

    private final CustomerRepository customerRepository;
    private final UserRepository userRepository;
    private final JobCardRepository jobCardRepository;
    private final JobCardPartRepository jobCardPartRepository;
    private final JobStatusHistoryRepository historyRepository;
    private final PublicBookingService publicBookingService;
    private final JobMapper jobMapper;

    @Transactional(readOnly = true)
    public CustomerProfileResponse getProfile(TechVisitUserPrincipal caller) {
        Customer customer = customerRepository.findByUserId(caller.getId())
                .orElseThrow(() -> new ResourceNotFoundException("Customer profile was not found."));
        String email = (customer.getEmail() != null && !customer.getEmail().isBlank())
                ? customer.getEmail()
                : caller.getEmail();
        return new CustomerProfileResponse(caller.getFullName(), customer.getPhone(), email);
    }

    @Transactional(readOnly = true)
    public List<PublicTrackResponse> listMyBookings(TechVisitUserPrincipal caller) {
        List<JobCard> jobs = jobCardRepository.findAllByCustomerUserIdOrderByCreatedAtDesc(caller.getId());
        if (jobs.isEmpty()) {
            return List.of();
        }
        List<Long> jobIds = jobs.stream().map(JobCard::getId).toList();
        Map<Long, List<JobCardPart>> partsByJobId = jobCardPartRepository
                .findByJobCardIdInOrderByAddedAtAscIdAsc(jobIds)
                .stream()
                .collect(Collectors.groupingBy(part -> part.getJobCard().getId()));
        Map<Long, List<JobStatusHistory>> historyByJobId = historyRepository
                .findByJobCardIdInAndInternalOnlyFalseOrderByChangedAtAscIdAsc(jobIds)
                .stream()
                .collect(Collectors.groupingBy(evt -> evt.getJobCard().getId()));

        return jobs.stream()
                .map(job -> jobMapper.toPublicTrackDto(
                        job,
                        partsByJobId.getOrDefault(job.getId(), List.of()),
                        historyByJobId.getOrDefault(job.getId(), List.of())
                ))
                .toList();
    }

    @Transactional(readOnly = true)
    public PublicTrackResponse getMyBooking(String jobNumber, TechVisitUserPrincipal caller) {
        String normalizedJobNumber = jobNumber == null ? "" : jobNumber.trim().toUpperCase();
        JobCard job = jobCardRepository.findDetailByJobNumberAndCustomerUserId(normalizedJobNumber, caller.getId())
                .orElseThrow(() -> new ResourceNotFoundException(BOOKING_NOT_FOUND));
        return publicBookingService.loadPublicTrackResponse(job);
    }

    @Transactional
    public PublicTrackResponse cancelMyBooking(
            String jobNumber,
            CancelBookingRequest request,
            TechVisitUserPrincipal caller
    ) {
        String normalizedJobNumber = jobNumber == null ? "" : jobNumber.trim().toUpperCase();
        JobCard ownedJob = jobCardRepository.findDetailByJobNumberAndCustomerUserId(normalizedJobNumber, caller.getId())
                .orElseThrow(() -> new ResourceNotFoundException(BOOKING_NOT_FOUND));
        JobCard locked = jobCardRepository.findByIdForUpdate(ownedJob.getId())
                .orElseThrow(() -> new ResourceNotFoundException(BOOKING_NOT_FOUND));
        User actor = userRepository.getReferenceById(caller.getId());
        return publicBookingService.cancelLockedJob(locked, request, actor);
    }
}
