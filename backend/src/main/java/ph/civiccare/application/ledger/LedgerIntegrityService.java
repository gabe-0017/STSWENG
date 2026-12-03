package ph.civiccare.application.ledger;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import ph.civiccare.application.outbox.ChainOutboxRepository;
import ph.civiccare.domain.ledger.LedgerSyncStatus;

/** Re-computes every hash in the ledger and compares the ledger with the outbox. */
@Service
public class LedgerIntegrityService {

    private static final int PAGE = 500;

    private final LedgerEntryRepository ledger;
    private final ChainOutboxRepository outbox;
    private final Clock clock;

    public LedgerIntegrityService(LedgerEntryRepository ledger, ChainOutboxRepository outbox, Clock clock) {
        this.ledger = ledger;
        this.outbox = outbox;
        this.clock = clock;
    }

    /**
     * @param intact       the chain is unbroken AND every confirmed outbox write has its ledger entry
     * @param brokenAtSeq  first entry whose hash or link does not match, or null
     * @param problem      plain-language reason when not intact, or null
     */
    public record Report(boolean intact, long entries, long confirmedWrites, long pendingWrites, long failedWrites,
                         String headHash, Long brokenAtSeq, String problem, Instant checkedAt) {
    }

    public record EntryView(long seq, String operation, String entryHash, Instant createdAt) {
    }

    @Transactional(readOnly = true)
    public Report check() {
        long expectedSeq = 1;
        String expectedPrev = HashChain.GENESIS;
        String head = null;
        Long brokenAt = null;
        String problem = null;
        long counted = 0;
        long cursor = 0;

        scan:
        while (true) {
            List<LedgerEntry> page = ledger.findBySeqGreaterThanOrderBySeqAsc(cursor, PageRequest.ofSize(PAGE));
            if (page.isEmpty()) {
                break;
            }
            for (LedgerEntry e : page) {
                counted++;
                if (e.seq() != expectedSeq) {
                    brokenAt = expectedSeq;
                    problem = "Entry " + expectedSeq + " is missing from the ledger.";
                    break scan;
                }
                if (!e.prevHash().equals(expectedPrev)) {
                    brokenAt = e.seq();
                    problem = "Entry " + e.seq() + " does not link to the entry before it.";
                    break scan;
                }
                String recomputed = HashChain.hash(e.seq(), e.prevHash(), e.operation(), e.payload(), e.createdAt());
                if (!recomputed.equals(e.entryHash())) {
                    brokenAt = e.seq();
                    problem = "Entry " + e.seq() + " was changed after it was written.";
                    break scan;
                }
                expectedSeq++;
                expectedPrev = e.entryHash();
                head = e.entryHash();
                cursor = e.seq();
            }
        }

        long confirmed = outbox.countByStatus(LedgerSyncStatus.CONFIRMED);
        long entries = ledger.count();
        if (problem == null && entries != confirmed) {
            problem = entries < confirmed
                    ? "Some confirmed writes have no ledger entry (entries were deleted)."
                    : "The ledger has entries that the outbox does not know about.";
        }
        return new Report(problem == null, entries, confirmed,
                outbox.countByStatus(LedgerSyncStatus.PENDING), outbox.countByStatus(LedgerSyncStatus.FAILED),
                head, brokenAt, problem, clock.instant());
    }

    @Transactional(readOnly = true)
    public List<EntryView> latest(int size) {
        int n = Math.max(1, Math.min(size, 50));
        return ledger.findAllByOrderBySeqDesc(PageRequest.ofSize(n)).stream()
                .map(e -> new EntryView(e.seq(), e.operation(), e.entryHash(), e.createdAt()))
                .toList();
    }
}
