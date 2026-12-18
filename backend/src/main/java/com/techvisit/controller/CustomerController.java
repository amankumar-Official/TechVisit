package com.techvisit.controller;

import com.techvisit.dto.admin.CustomerLookupRequest;
import com.techvisit.dto.admin.CustomerLookupResponse;
import com.techvisit.service.CustomerService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/customers")
@RequiredArgsConstructor
public class CustomerController {

    private final CustomerService customerService;

    @PostMapping("/lookup")
    public ResponseEntity<CustomerLookupResponse> lookup(@Valid @RequestBody CustomerLookupRequest request) {
        return ResponseEntity.ok(customerService.lookupByPhone(request));
    }
}
