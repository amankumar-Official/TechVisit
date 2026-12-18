package com.techvisit.controller;

import com.techvisit.dto.admin.CreateSparePartRequest;
import com.techvisit.dto.admin.SparePartResponse;
import com.techvisit.dto.admin.UpdateSparePartRequest;
import com.techvisit.service.SparePartService;
import jakarta.validation.Valid;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/spare-parts")
@RequiredArgsConstructor
public class SparePartController {

    private final SparePartService sparePartService;

    @GetMapping
    public ResponseEntity<List<SparePartResponse>> listSpareParts() {
        return ResponseEntity.ok(sparePartService.listSpareParts());
    }

    @PostMapping
    public ResponseEntity<SparePartResponse> createSparePart(@Valid @RequestBody CreateSparePartRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(sparePartService.createSparePart(request));
    }

    @PutMapping("/{id}")
    public ResponseEntity<SparePartResponse> updateSparePart(
            @PathVariable Long id,
            @Valid @RequestBody UpdateSparePartRequest request
    ) {
        return ResponseEntity.ok(sparePartService.updateSparePart(id, request));
    }
}
