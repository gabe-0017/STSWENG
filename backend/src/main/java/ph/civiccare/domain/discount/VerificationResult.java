package ph.civiccare.domain.discount;

import java.time.LocalDate;
import ph.civiccare.domain.registration.RecordType;

/**
 * What an establishment is allowed to learn about an ID: its type, whether the age rule holds
 * (Senior Citizen IDs only) and its expiry. Never a name, birth date, address or disability.
 * Details are only filled in for VALID IDs.
 */
public record VerificationResult(
        VerificationOutcome outcome,
        RecordType recordType,
        Boolean seniorAgeConfirmed,
        LocalDate validUntil) {

    static VerificationResult withoutDetails(VerificationOutcome outcome) {
        return new VerificationResult(outcome, null, null, null);
    }
}
