package com.techvisit.repository;

import com.techvisit.entity.SparePart;
import jakarta.persistence.LockModeType;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface SparePartRepository extends JpaRepository<SparePart, Long> {

    Optional<SparePart> findBySkuIgnoreCase(String sku);

    boolean existsBySkuIgnoreCase(String sku);

    List<SparePart> findAllByOrderByPartNameAsc();

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT s FROM SparePart s WHERE s.id = :id")
    Optional<SparePart> findByIdForUpdate(@Param("id") Long id);

    @Query("SELECT COUNT(s) FROM SparePart s WHERE s.stockQuantity <= s.lowStockThreshold")
    long countLowStockParts();
}
