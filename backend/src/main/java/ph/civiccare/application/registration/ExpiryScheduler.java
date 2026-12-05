package ph.civiccare.application.registration;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import ph.civiccare.domain.registration.RegistrationService;

/**
 * Daily expiry job: IDs whose validity date has passed become EXPIRED (and are written to the ledger).
 * Runs just after midnight Philippine time, and also once at startup: the free Render instance sleeps when idle and
 * may be asleep at midnight, but it always starts up again on the next visit.
 * ID checks at the counter already refuse expired cards by date, so a late run never lets an expired card through;
 * it only keeps statuses, dashboards and the ledger up to date.
 * Turned off in tests (civiccare.expiry.job-enabled=false).
 */
@Component
@EnableScheduling
@ConditionalOnProperty(name = "civiccare.expiry.job-enabled", havingValue = "true", matchIfMissing = true)
public class ExpiryScheduler {

    private static final Logger log = LoggerFactory.getLogger(ExpiryScheduler.class);
    /** Safety stop: at most this many batches per run. */
    private static final int MAX_ROUNDS = 100;

    private final RegistrationService registrations;

    public ExpiryScheduler(RegistrationService registrations) {
        this.registrations = registrations;
    }

    @EventListener(ApplicationReadyEvent.class)
    void onStartup() {
        // Own thread, so startup (and Render's health check) does not wait for it
        Thread.startVirtualThread(this::run);
    }

    @Scheduled(cron = "0 5 0 * * *", zone = "Asia/Manila")
    void daily() {
        run();
    }

    void run() {
        try {
            int total = 0;
            for (int round = 0; round < MAX_ROUNDS; round++) {
                int expired = registrations.expireDue();
                if (expired == 0) {
                    break;
                }
                total += expired;
            }
            if (total > 0) {
                log.info("Expiry job: {} ID(s) marked as expired", total);
            }
        } catch (RuntimeException e) {
            // A record changed at the same moment (optimistic locking) or the database is asleep: the next run retries
            log.warn("Expiry job stopped: {}", e.toString());
        }
    }
}
