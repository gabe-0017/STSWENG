package ph.civiccare.domain.registration;

import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;

public interface IdCardRepository extends JpaRepository<IdCard, UUID> {

    Optional<IdCard> findByRegistrationId(UUID registrationId);

    /** Loads the registration and its citizen in one query, for ID checks at the counter. */
    @EntityGraph(attributePaths = {"registration", "registration.citizen"})
    Optional<IdCard> findByCardNumber(String cardNumber);
}
