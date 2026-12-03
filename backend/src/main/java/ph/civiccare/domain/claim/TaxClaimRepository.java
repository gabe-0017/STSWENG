package ph.civiccare.domain.claim;

import java.math.BigDecimal;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface TaxClaimRepository extends JpaRepository<TaxClaim, UUID> {

    Page<TaxClaim> findByEstablishmentId(UUID establishmentId, Pageable pageable);

    Page<TaxClaim> findByStatus(ClaimStatus status, Pageable pageable);

    Page<TaxClaim> findAllBy(Pageable pageable);

    long countByStatus(ClaimStatus status);

    /** Null when no claim has that status. */
    @Query("select sum(c.totalDiscount) from TaxClaim c where c.status = :status")
    BigDecimal totalByStatus(@Param("status") ClaimStatus status);
}
