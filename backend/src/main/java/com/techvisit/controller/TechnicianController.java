package com.techvisit.controller;

import com.techvisit.dto.admin.CreateTechnicianRequest;
import com.techvisit.dto.admin.TechnicianProfileResponse;
import com.techvisit.dto.admin.TechnicianSummaryDto;
import com.techvisit.dto.admin.UpdateTechnicianActiveRequest;
import com.techvisit.service.TechnicianService;
import jakarta.validation.Valid;
import java.util.List;
import lombok.RequiredArgsConstructor;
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
@RequestMapping("/api/users/technicians")
@RequiredArgsConstructor
public class TechnicianController {

    private final TechnicianService technicianService;

    @GetMapping
    public ResponseEntity<List<TechnicianSummaryDto>> listTechnicians() {
        return ResponseEntity.ok(technicianService.listTechnicians());
    }

    @GetMapping("/{id}/profile")
    public ResponseEntity<TechnicianProfileResponse> getTechnicianProfile(@PathVariable Long id) {
        return ResponseEntity.ok(technicianService.getTechnicianProfile(id));
    }

    @PostMapping
    public ResponseEntity<TechnicianSummaryDto> createTechnician(
            @Valid @RequestBody CreateTechnicianRequest request
    ) {
        return ResponseEntity.status(HttpStatus.CREATED).body(technicianService.createTechnician(request));
    }

    @PatchMapping("/{id}/active")
    public ResponseEntity<TechnicianSummaryDto> updateTechnicianActive(
            @PathVariable Long id,
            @Valid @RequestBody UpdateTechnicianActiveRequest request
    ) {
        return ResponseEntity.ok(technicianService.updateTechnicianActive(id, request));
    }
}
