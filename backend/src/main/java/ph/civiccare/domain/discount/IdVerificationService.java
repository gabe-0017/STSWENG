package ph.civiccare.domain.discount;

import java.time.Clock;
import java.time.LocalDate;
import java.util.Locale;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import ph.civiccare.domain.audit.AuditAction;
import ph.civiccare.domain.audit.AuditTrail;
import ph.civiccare.domain.common.Require;
import ph.civiccare.domain.registration.BirthDate;
import ph.civiccare.domain.registration.IdCard;
import ph.civiccare.domain.registration.IdCardRepository;
import ph.civiccare.domain.registration.RecordType;
import ph.civiccare.domain.registration.Registration;
import ph.civiccare.domain.registration.RegistrationService;

/** Checks an ID number against the registry and discloses only the minimum an establishment needs. */
@Service
public class IdVerificationService {

    private final IdCardRepository idCards;
    private final AuditTrail audit;
    private final Clock clock;

    public IdVerificationService(IdCardRepository idCards, AuditTrail audit, Clock clock) {
        this.idCards = idCards;
        this.audit = audit;
        this.clock = clock;
    }

    /** An ID check requested by an establishment. Checks of IDs that exist are written to the audit log. */
    @Transactional
    public VerificationResult verify(UUID verifierId, String cardNumber) {
        Lookup lookup = lookup(cardNumber);
        if (lookup.cardId() != null) {
            audit.record(verifierId, AuditAction.ID_VERIFIED, lookup.cardId(), lookup.result().outcome().name());
        }
        return lookup.result();
    }

    /** What was found for a card number. cardId is null when the number is not in the registry. */
    record Lookup(VerificationResult result, UUID cardId) {
    }

    /** Card numbers are accepted in any case and with stray spaces. */
    static String normalizeCardNumber(String cardNumber) {
        return Require.notBlank(cardNumber, "cardNumber").trim().toUpperCase(Locale.ROOT);
    }

    /** Runs inside the caller's transaction. */
    Lookup lookup(String cardNumber) {
        String normalized = normalizeCardNumber(cardNumber);
        IdCard card = idCards.findByCardNumber(normalized).orElse(null);
        if (card == null) {
            return new Lookup(VerificationResult.withoutDetails(VerificationOutcome.NOT_FOUND), null);
        }
        Registration registration = card.registration();
        LocalDate today = LocalDate.now(clock.withZone(RegistrationService.PH_ZONE));
        if (!registration.isActive()) {
            return new Lookup(VerificationResult.withoutDetails(VerificationOutcome.NOT_ACTIVE), card.id());
        }
        if (card.validUntil().isBefore(today)) {
            return new Lookup(VerificationResult.withoutDetails(VerificationOutcome.EXPIRED), card.id());
        }
        RecordType type = registration.recordType();
        BirthDate birthDate = registration.citizen().birthDate();
        Boolean seniorAgeConfirmed = type == RecordType.SC ? birthDate.isSeniorOn(today) : null;
        return new Lookup(
                new VerificationResult(VerificationOutcome.VALID, type, seniorAgeConfirmed, card.validUntil()),
                card.id());
    }
}
