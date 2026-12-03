package ph.civiccare.domain.discount;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface DiscountTransactionRepository extends JpaRepository<DiscountTransaction, UUID> {

    Page<DiscountTransaction> findByEstablishmentId(UUID establishmentId, Pageable pageable);

    long countByEstablishmentId(UUID establishmentId);

    long countByEstablishmentIdAndCreatedAtGreaterThanEqual(UUID establishmentId, Instant since);

    /** Null when the establishment has no transactions yet. */
    @Query("select sum(t.discountAmount) from DiscountTransaction t where t.establishmentId = :establishmentId")
    BigDecimal totalDiscountGiven(@Param("establishmentId") UUID establishmentId);
}
