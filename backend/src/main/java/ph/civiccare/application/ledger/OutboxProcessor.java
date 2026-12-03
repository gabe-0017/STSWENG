package ph.civiccare.application.ledger;

import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import ph.civiccare.application.outbox.ChainOutboxEntry;
import ph.civiccare.application.outbox.ChainOutboxRepository;
import ph.civiccare.domain.ledger.LedgerSyncStatus;

/**
 * Moves pending outbox rows into the hash-chained ledger, oldest first. Each row is handled in its own
 * transaction, so one bad row never blocks the others; failures are retried with a growing delay.
 */
@Service
public class OutboxProcessor {

    private static final Logger log = LoggerFactory.getLogger(OutboxProcessor.class);

    static final int BATCH_SIZE = 20;
    static final int MAX_ATTEMPTS = 8;

    private final ChainOutboxRepository outbox;
    private final LedgerEntryRepository ledger;
    private final TransactionTemplate tx;
    private final Clock clock;

    public OutboxProcessor(ChainOutboxRepository outbox, LedgerEntryRepository ledger,
                           PlatformTransactionManager transactionManager, Clock clock) {
        this.outbox = outbox;
        this.ledger = ledger;
        this.tx = new TransactionTemplate(transactionManager);
        this.clock = clock;
    }

    /** Processes one batch and returns how many rows were written to the ledger. */
    public int processBatch() {
        Instant now = clock.instant();
        List<UUID> due = tx.execute(status -> outbox
                .findByStatusAndNextAttemptAtLessThanEqualOrderByCreatedAtAsc(
                        LedgerSyncStatus.PENDING, now, PageRequest.ofSize(BATCH_SIZE))
                .stream().map(ChainOutboxEntry::id).toList());
        if (due == null) {
            return 0;
        }
        int written = 0;
        for (UUID id : due) {
            try {
                tx.executeWithoutResult(status -> append(id));
                written++;
            } catch (RuntimeException e) {
                log.warn("Ledger write failed for outbox row {}: {}", id, e.toString());
                tx.executeWithoutResult(status -> outbox.findById(id).ifPresent(entry ->
                        entry.recordFailure(e.toString(), clock.instant(), MAX_ATTEMPTS)));
            }
        }
        return written;
    }

    private void append(UUID outboxId) {
        ChainOutboxEntry pending = outbox.findById(outboxId).orElseThrow();
        if (pending.status() != LedgerSyncStatus.PENDING) {
            return;
        }
        LedgerEntry last = ledger.findTopByOrderBySeqDesc().orElse(null);
        long seq = last == null ? 1 : last.seq() + 1;
        String prevHash = last == null ? HashChain.GENESIS : last.entryHash();
        // Milliseconds only, so the timestamp survives the round trip through Postgres unchanged
        Instant createdAt = clock.instant().truncatedTo(ChronoUnit.MILLIS);
        String operation = pending.operation().name();
        String hash = HashChain.hash(seq, prevHash, operation, pending.payload(), createdAt);

        ledger.saveAndFlush(new LedgerEntry(seq, pending.id(), pending.registrationId(), operation,
                pending.payload(), prevHash, hash, createdAt));
        pending.confirm(hash);
    }
}
