package ph.civiccare.domain.discount;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface DiscountTransactionRepository extends JpaRepository<DiscountTransaction, UUID> {

    Page<DiscountTransaction> findByEstablishmentId(UUID establishmentId, Pageable pageable);

    Optional<DiscountTransaction> findByEstablishmentIdAndIdempotencyKey(UUID establishmentId, String idempotencyKey);

    long countByEstablishmentId(UUID establishmentId);

    long countByEstablishmentIdAndCreatedAtGreaterThanEqual(UUID establishmentId, Instant since);

    /** Null when the establishment has no transactions yet. */
    @Query("select sum(t.discountAmount) from DiscountTransaction t where t.establishmentId = :establishmentId")
    BigDecimal totalDiscountGiven(@Param("establishmentId") UUID establishmentId);

    /** Discounts given to any ID that belongs to this citizen account, newest first (ordering is in the query). */
    @Query(value = "select t from DiscountTransaction t where t.idCardId in "
            + "(select c.id from IdCard c where c.registration.citizen.account.id = :accountId) "
            + "order by t.createdAt desc",
            countQuery = "select count(t) from DiscountTransaction t where t.idCardId in "
            + "(select c.id from IdCard c where c.registration.citizen.account.id = :accountId)")
    Page<DiscountTransaction> findForCitizen(@Param("accountId") UUID accountId, Pageable pageable);

    /** Null when the citizen has no discounts yet. */
    @Query("select sum(t.discountAmount) from DiscountTransaction t where t.idCardId in "
            + "(select c.id from IdCard c where c.registration.citizen.account.id = :accountId)")
    BigDecimal totalSavedForCitizen(@Param("accountId") UUID accountId);

    List<DiscountTransaction> findByEstablishmentIdAndClaimIdIsNull(UUID establishmentId);

    List<DiscountTransaction> findByClaimId(UUID claimId);

    /** Null when nothing has been logged anywhere yet. */
    @Query("select sum(t.discountAmount) from DiscountTransaction t")
    BigDecimal totalDiscountAllEstablishments();
}
