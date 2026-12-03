package ph.civiccare.application.outbox;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import ph.civiccare.domain.ledger.LedgerSyncStatus;

public interface ChainOutboxRepository extends JpaRepository<ChainOutboxEntry, UUID> {

    Optional<ChainOutboxEntry> findFirstByRegistrationIdOrderByCreatedAtDesc(UUID registrationId);

    List<ChainOutboxEntry> findByRegistrationIdOrderByCreatedAtAsc(UUID registrationId);

    List<ChainOutboxEntry> findByStatusAndNextAttemptAtLessThanEqualOrderByCreatedAtAsc(
            LedgerSyncStatus status, Instant now, Pageable pageable);

    long countByStatus(LedgerSyncStatus status);
}
