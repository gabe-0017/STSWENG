package ph.civiccare.domain.registration;

import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface IdCardRepository extends JpaRepository<IdCard, UUID> {

    Optional<IdCard> findByRegistrationId(UUID registrationId);

    /** Loads the registration and its citizen in one query, for ID checks at the counter. */
    @EntityGraph(attributePaths = {"registration", "registration.citizen"})
    Optional<IdCard> findByCardNumber(String cardNumber);

    /** Same, by card id: a scanned QR code names the card by id. */
    @EntityGraph(attributePaths = {"registration", "registration.citizen"})
    Optional<IdCard> findWithRegistrationById(UUID id);

    /** A citizen's cards whose registration is in one of the given states, oldest first. */
    @EntityGraph(attributePaths = "registration")
    List<IdCard> findByRegistrationCitizenAccountIdAndRegistrationStatusInOrderByIssuedAtAsc(
            UUID accountId, Collection<RegistrationStatus> statuses);

    /** Cards still counted as active although their validity date is before the given day (daily expiry job). */
    @Query("""
            select c from IdCard c join fetch c.registration r join fetch r.citizen
            where r.status in :statuses and c.validUntil < :day
            order by c.validUntil asc""")
    List<IdCard> findActiveValidBefore(@Param("statuses") Collection<RegistrationStatus> statuses,
                                       @Param("day") LocalDate day, Pageable pageable);
}
