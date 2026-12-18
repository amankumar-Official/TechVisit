package com.techvisit.service;

import com.techvisit.dto.admin.CreateSparePartRequest;
import com.techvisit.dto.admin.SparePartResponse;
import com.techvisit.dto.admin.UpdateSparePartRequest;
import com.techvisit.entity.SparePart;
import com.techvisit.exception.ConflictException;
import com.techvisit.exception.ResourceNotFoundException;
import com.techvisit.repository.SparePartRepository;
import com.techvisit.util.PricingCalculator;
import java.util.List;
import java.util.Objects;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class SparePartService {

    private final SparePartRepository sparePartRepository;

    @Transactional(readOnly = true)
    public List<SparePartResponse> listSpareParts() {
        return sparePartRepository.findAllByOrderByPartNameAsc().stream()
                .map(this::toResponse)
                .toList();
    }

    @Transactional
    public SparePartResponse createSparePart(CreateSparePartRequest request) {
        String cleanSku = request.sku().trim().toUpperCase();
        if (sparePartRepository.existsBySkuIgnoreCase(cleanSku)) {
            throw new ConflictException("A spare part with SKU '" + cleanSku + "' already exists.");
        }

        SparePart part = new SparePart();
        part.setPartName(request.partName().trim());
        part.setSku(cleanSku);
        part.setUnitPrice(PricingCalculator.scale2(request.unitPrice()));
        part.setStockQuantity(request.stockQuantity());
        part.setLowStockThreshold(request.lowStockThreshold() != null ? request.lowStockThreshold() : 5);

        return toResponse(sparePartRepository.saveAndFlush(part));
    }

    @Transactional
    public SparePartResponse updateSparePart(Long id, UpdateSparePartRequest request) {
        SparePart part = sparePartRepository.findByIdForUpdate(id)
                .orElseThrow(() -> new ResourceNotFoundException("Spare part not found."));

        if (!Objects.equals(part.getVersion(), request.version())) {
            throw new ConflictException("Spare part was updated concurrently. Refresh and retry.");
        }

        String cleanSku = request.sku().trim().toUpperCase();
        sparePartRepository.findBySkuIgnoreCase(cleanSku)
                .filter(existing -> !Objects.equals(existing.getId(), id))
                .ifPresent(existing -> {
                    throw new ConflictException("Another spare part already uses SKU '" + cleanSku + "'.");
                });

        part.setPartName(request.partName().trim());
        part.setSku(cleanSku);
        part.setUnitPrice(PricingCalculator.scale2(request.unitPrice()));
        part.setStockQuantity(request.stockQuantity());
        part.setLowStockThreshold(request.lowStockThreshold());

        return toResponse(sparePartRepository.saveAndFlush(part));
    }

    private SparePartResponse toResponse(SparePart part) {
        return new SparePartResponse(
                part.getId(),
                part.getPartName(),
                part.getSku(),
                part.getUnitPrice(),
                part.getStockQuantity(),
                part.getLowStockThreshold(),
                part.getVersion()
        );
    }
}
