package ph.civiccare.application.ledger;

import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

public interface LedgerEntryRepository extends JpaRepository<LedgerEntry, Long> {

    Optional<LedgerEntry> findTopByOrderBySeqDesc();

    List<LedgerEntry> findBySeqGreaterThanOrderBySeqAsc(long seq, Pageable pageable);

    List<LedgerEntry> findAllByOrderBySeqDesc(Pageable pageable);
}
