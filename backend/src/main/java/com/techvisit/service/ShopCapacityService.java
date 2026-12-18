package com.techvisit.service;

import com.techvisit.entity.User;
import com.techvisit.enums.Role;
import com.techvisit.exception.ConflictException;
import com.techvisit.repository.JobCardRepository;
import com.techvisit.repository.UserRepository;
import java.time.Instant;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

/**
 * Enforces shop-wide two-hour window capacity against the active technician roster.
 */
@Service
@RequiredArgsConstructor
public class ShopCapacityService {

    private final UserRepository userRepository;
    private final JobCardRepository jobCardRepository;

    public List<User> lockActiveTechnicians() {
        return userRepository.findAllActiveByRoleOrderByIdAscForUpdate(Role.TECHNICIAN);
    }

    public void assertWindowHasCapacity(
            int activeTechnicianCount,
            Instant visitStart,
            Instant visitEnd,
            Long excludeJobId
    ) {
        if (activeTechnicianCount <= 0) {
            throw new ConflictException("No active technicians are currently available to take bookings.");
        }
        long reserved = jobCardRepository.countOverlappingBookings(
                JobStatusPolicy.CAPACITY_RESERVING_STATUSES,
                visitStart,
                visitEnd,
                excludeJobId
        );
        if (reserved >= activeTechnicianCount) {
            throw new ConflictException("Selected visit window is full. Please choose another available window.");
        }
    }

    public boolean hasAvailableCapacity(Instant visitStart, Instant visitEnd) {
        long activeCount = userRepository.countByRoleAndActiveTrue(Role.TECHNICIAN);
        if (activeCount <= 0) {
            return false;
        }
        long reserved = jobCardRepository.countOverlappingBookings(
                JobStatusPolicy.CAPACITY_RESERVING_STATUSES,
                visitStart,
                visitEnd,
                null
        );
        return reserved < activeCount;
    }
}
