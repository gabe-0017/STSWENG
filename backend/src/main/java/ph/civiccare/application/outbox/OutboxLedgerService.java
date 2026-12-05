package ph.civiccare.application.outbox;

import java.time.Clock;
import java.util.Optional;
import java.util.UUID;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import ph.civiccare.domain.ledger.LedgerService;
import ph.civiccare.domain.ledger.LedgerSyncStatus;
import ph.civiccare.domain.registration.IdCard;
import ph.civiccare.domain.registration.Registration;

/**
 * Queues ledger writes in chain_outbox instead of calling the blockchain directly,
 * so requests never wait on it. The payload holds only the HMAC, type and expiry: no personal data.
 */
@Service
public class OutboxLedgerService implements LedgerService {

    private final ChainOutboxRepository outbox;
    private final Clock clock;
    private final ApplicationEventPublisher events;

    public OutboxLedgerService(ChainOutboxRepository outbox, Clock clock, ApplicationEventPublisher events) {
        this.outbox = outbox;
        this.clock = clock;
        this.events = events;
    }

    @Override
    public void anchorApproval(Registration registration, IdCard card) {
        String payload = "{\"idHmac\":\"%s\",\"recordType\":\"%s\",\"validUntil\":\"%s\"}".formatted(
                registration.citizen().idHmac().hex(), registration.recordType(), card.validUntil());
        outbox.save(new ChainOutboxEntry(registration.id(), OutboxOperation.REGISTER, payload, clock.instant()));
        events.publishEvent(new OutboxQueued());
    }

    @Override
    public void anchorRevocation(Registration registration) {
        String payload = "{\"idHmac\":\"%s\"}".formatted(registration.citizen().idHmac().hex());
        outbox.save(new ChainOutboxEntry(registration.id(), OutboxOperation.REVOKE, payload, clock.instant()));
        events.publishEvent(new OutboxQueued());
    }

    @Override
    public void anchorExpiry(Registration registration) {
        String payload = "{\"idHmac\":\"%s\"}".formatted(registration.citizen().idHmac().hex());
        outbox.save(new ChainOutboxEntry(registration.id(), OutboxOperation.EXPIRE, payload, clock.instant()));
        events.publishEvent(new OutboxQueued());
    }

    @Override
    public Optional<LedgerSyncStatus> syncStatus(UUID registrationId) {
        return outbox.findFirstByRegistrationIdOrderByCreatedAtDesc(registrationId).map(ChainOutboxEntry::status);
    }
}
