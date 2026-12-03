package ph.civiccare.application.ledger;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;
import ph.civiccare.application.outbox.OutboxQueued;

/**
 * Runs the outbox processor right after an approval or revocation commits (so the ledger entry appears
 * within a second or two), plus a slow hourly sweep that retries anything that failed. It deliberately does
 * not poll every few seconds: that would keep the free Neon database awake all day.
 * Turned off in tests (civiccare.ledger.processor-enabled=false).
 */
@Component
@EnableScheduling
@ConditionalOnProperty(name = "civiccare.ledger.processor-enabled", havingValue = "true", matchIfMissing = true)
public class OutboxScheduler {

    private static final Logger log = LoggerFactory.getLogger(OutboxScheduler.class);
    private static final int MAX_ROUNDS = 50;

    private final OutboxProcessor processor;

    public OutboxScheduler(OutboxProcessor processor) {
        this.processor = processor;
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    void onQueued(OutboxQueued event) {
        // Own thread: the person who pressed Approve should not wait for the ledger
        Thread.startVirtualThread(this::drain);
    }

    @Scheduled(initialDelay = 60_000, fixedDelay = 3_600_000)
    void sweep() {
        drain();
    }

    private void drain() {
        try {
            int rounds = 0;
            while (processor.processBatch() > 0 && rounds++ < MAX_ROUNDS) {
                // keep going until nothing is due
            }
        } catch (RuntimeException e) {
            log.warn("Ledger processing stopped: {}", e.toString());
        }
    }
}
