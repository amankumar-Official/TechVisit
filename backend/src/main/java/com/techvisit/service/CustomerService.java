package com.techvisit.service;

import com.techvisit.dto.admin.CustomerLookupRequest;
import com.techvisit.dto.admin.CustomerLookupResponse;
import com.techvisit.repository.CustomerRepository;
import com.techvisit.util.PhoneNormalizer;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class CustomerService {

    private final CustomerRepository customerRepository;

    @Transactional(readOnly = true)
    public CustomerLookupResponse lookupByPhone(CustomerLookupRequest request) {
        String normalizedPhone = PhoneNormalizer.normalize(request.phone());
        return customerRepository.findByPhone(normalizedPhone)
                .map(c -> new CustomerLookupResponse(
                        true,
                        new CustomerLookupResponse.CustomerDto(
                                c.getId(),
                                c.getName(),
                                c.getPhone(),
                                c.getEmail(),
                                c.getCreatedAt()
                        )
                ))
                .orElseGet(() -> new CustomerLookupResponse(false, null));
    }
}
