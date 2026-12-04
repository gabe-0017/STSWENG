package ph.civiccare.domain.discount;

import java.time.Clock;
import java.time.LocalDate;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import ph.civiccare.domain.audit.AuditAction;
import ph.civiccare.domain.audit.AuditTrail;
import ph.civiccare.domain.common.Require;
import ph.civiccare.domain.registration.BirthDate;
import ph.civiccare.domain.registration.IdCard;
import ph.civiccare.domain.registration.IdCardRepository;
import ph.civiccare.domain.registration.IdCardTokens;
import ph.civiccare.domain.registration.RecordType;
import ph.civiccare.domain.registration.Registration;
import ph.civiccare.domain.registration.RegistrationService;
import ph.civiccare.domain.registration.RegistrationStatus;

/**
 * Checks an ID against the registry and discloses only the minimum an establishment needs. The ID is identified by
 * its scanned QR code or by its typed card number; both give the same answer.
 */
@Service
public class IdVerificationService {

    private final IdCardRepository idCards;
    private final IdCardTokens tokens;
    private final AuditTrail audit;
    private final Clock clock;

    public IdVerificationService(IdCardRepository idCards, IdCardTokens tokens, AuditTrail audit, Clock clock) {
        this.idCards = idCards;
        this.tokens = tokens;
        this.audit = audit;
        this.clock = clock;
    }

    /** An ID check requested by an establishment. Checks of IDs that exist are written to the audit log. */
    @Transactional
    public VerificationResult verify(UUID verifierId, IdReference id) {
        Lookup lookup = lookup(id);
        if (lookup.cardId() != null) {
            audit.record(verifierId, AuditAction.ID_VERIFIED, lookup.cardId(),
                    lookup.result().outcome().name() + (id.isQrCode() ? " (QR)" : " (card number)"));
        }
        return lookup.result();
    }

    /** What was found. cardId is null when no card matches (unknown number, or a QR code that is not genuine). */
    record Lookup(VerificationResult result, UUID cardId) {
    }

    /** Card numbers are accepted in any case and with stray spaces. */
    static String normalizeCardNumber(String cardNumber) {
        return Require.notBlank(cardNumber, "cardNumber").trim().toUpperCase(Locale.ROOT);
    }

    /** Runs inside the caller's transaction. */
    Lookup lookup(IdReference id) {
        LocalDate today = LocalDate.now(clock.withZone(RegistrationService.PH_ZONE));
        if (!id.isQrCode()) {
            return idCards.findByCardNumber(normalizeCardNumber(id.cardNumber()))
                    .map(card -> evaluate(card, card.validUntil(), today))
                    .orElseGet(() -> new Lookup(VerificationResult.withoutDetails(VerificationOutcome.NOT_FOUND), null));
        }
        Optional<IdCardTokens.Claims> claims = tokens.read(id.qrToken());
        if (claims.isEmpty()) {
            return new Lookup(VerificationResult.withoutDetails(VerificationOutcome.NOT_GENUINE), null);
        }
        return idCards.findWithRegistrationById(claims.get().cardId())
                .map(card -> evaluate(card, earlier(card.validUntil(), claims.get().validUntil()), today))
                .orElseGet(() -> new Lookup(VerificationResult.withoutDetails(VerificationOutcome.NOT_FOUND), null));
    }

    /** The card the reference points to, without judging it; used to match idempotent retries. */
    Optional<UUID> cardIdOf(IdReference id) {
        if (!id.isQrCode()) {
            return idCards.findByCardNumber(normalizeCardNumber(id.cardNumber())).map(IdCard::id);
        }
        return tokens.read(id.qrToken()).map(IdCardTokens.Claims::cardId);
    }

    /** Status first (expired by the daily job, or revoked), then the validity date, then the minimal details. */
    private static Lookup evaluate(IdCard card, LocalDate validUntil, LocalDate today) {
        Registration registration = card.registration();
        if (registration.status() == RegistrationStatus.EXPIRED) {
            return new Lookup(VerificationResult.withoutDetails(VerificationOutcome.EXPIRED), card.id());
        }
        if (!registration.isActive()) {
            return new Lookup(VerificationResult.withoutDetails(VerificationOutcome.NOT_ACTIVE), card.id());
        }
        if (validUntil.isBefore(today)) {
            return new Lookup(VerificationResult.withoutDetails(VerificationOutcome.EXPIRED), card.id());
        }
        RecordType type = registration.recordType();
        BirthDate birthDate = registration.citizen().birthDate();
        Boolean seniorAgeConfirmed = type == RecordType.SC ? birthDate.isSeniorOn(today) : null;
        return new Lookup(
                new VerificationResult(VerificationOutcome.VALID, type, seniorAgeConfirmed, card.validUntil()),
                card.id());
    }

    private static LocalDate earlier(LocalDate a, LocalDate b) {
        return a.isBefore(b) ? a : b;
    }
}
